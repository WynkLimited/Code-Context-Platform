package com.wynk.codecontext.port.contract.extract;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SingleMemberAnnotationExpr;
import com.github.javaparser.ast.expr.NormalAnnotationExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import com.wynk.codecontext.runtime.ServiceRegistryService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Type-based Java HTTP client extractor using JavaParser AST.
 * Detects RestTemplate, WebClient, RestClient, FeignClient, OkHttp, Apache HttpClient, and Retrofit calls,
 * resolves base URLs through environment-scoped configuration, folds path expressions, and records
 * the enclosing calling method symbol.
 */
final class JavaHttpClientAstExtractor {

    record ClientCall(
            String httpMethod,
            String path,
            String targetService,
            String environment,
            String provenance,
            double confidence,
            String framework,
            String callingMethod,
            int line,
            String unresolvedConfigKey,
            String resolvedBaseUrl) {}

    private static final Set<String> HTTP_CLIENT_TYPES = Set.of(
            "RestTemplate", "WebClient", "WebClient.Builder", "RestClient", "RestClient.Builder",
            "OkHttpClient", "CloseableHttpClient", "HttpClient");

    private JavaHttpClientAstExtractor() {}

    static List<ClientCall> extract(
            String fileContent,
            Map<String, String> constants,
            Map<String, Map<String, String>> propsByEnv,
            List<ServiceRegistryService.ServiceAlias> knownAliases) {
        if (fileContent == null || fileContent.isBlank()) return List.of();
        CompilationUnit cu;
        try {
            cu = StaticJavaParser.parse(fileContent);
        } catch (Exception ignored) {
            return List.of();
        }
        var calls = new ArrayList<ClientCall>();
        String pkg = cu.getPackageDeclaration().map(p -> p.getNameAsString()).orElse("");

        for (ClassOrInterfaceDeclaration type : cu.findAll(ClassOrInterfaceDeclaration.class)) {
            String className = pkg.isBlank() ? type.getNameAsString() : pkg + "." + type.getNameAsString();
            var fieldTypes = new LinkedHashMap<String, String>();
            var fieldValues = new LinkedHashMap<String, String>();
            var clientBaseUrls = new LinkedHashMap<String, String>();

            // Check @FeignClient on interface
            String feignTarget = null;
            String feignUrlExpr = null;
            for (AnnotationExpr ann : type.getAnnotations()) {
                if (ann.getNameAsString().endsWith("FeignClient")) {
                    feignTarget = annotationAttr(ann, "name");
                    if (feignTarget == null) feignTarget = annotationAttr(ann, "value");
                    feignUrlExpr = annotationAttr(ann, "url");
                }
            }

            // Collect @ConfigurationProperties prefix if present
            String configPrefix = null;
            for (AnnotationExpr ann : type.getAnnotations()) {
                if (ann.getNameAsString().endsWith("ConfigurationProperties")) {
                    configPrefix = annotationAttr(ann, "prefix");
                    if (configPrefix == null) configPrefix = annotationAttr(ann, "value");
                }
            }

            // Collect fields: client types, @Value("${...}") bindings, and inline initializers
            for (FieldDeclaration field : type.getFields()) {
                String typeName = simpleTypeName(field.getElementType().asString());
                String valueKey = extractValuePlaceholder(field.getAnnotations());
                for (VariableDeclarator var : field.getVariables()) {
                    String name = var.getNameAsString();
                    if (HTTP_CLIENT_TYPES.contains(typeName)) {
                        fieldTypes.put(name, typeName);
                    }
                    if (valueKey != null) {
                        fieldValues.put(name, "${" + valueKey + "}");
                    } else if (configPrefix != null && field.getElementType().asString().equals("String")) {
                        fieldValues.put(name, "${" + configPrefix + "." + name + "}");
                    }
                    var.getInitializer().ifPresent(init -> {
                        String baseUrl = findBaseUrlInChain(init, constants, fieldValues);
                        if (baseUrl != null) clientBaseUrls.put(name, baseUrl);
                        String literal = foldExpression(init, constants, fieldValues);
                        if (literal != null) fieldValues.putIfAbsent(name, literal);
                    });
                }
            }

            for (MethodDeclaration method : type.getMethods()) {
                String callingMethod = className + "#" + method.getNameAsString() + "(" +
                        String.join(",", method.getParameters().stream()
                                .map(p -> simpleTypeName(p.getType().asString())).toList()) + ")";

                // Retrofit interface annotations
                for (AnnotationExpr ann : method.getAnnotations()) {
                    String annName = ann.getNameAsString();
                    if (Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS").contains(annName)) {
                        String rawPath = annotationAttr(ann, "value");
                        if (rawPath != null) {
                            int line = method.getBegin().map(p -> p.line).orElse(1);
                            emitCall(annName, rawPath, null, "retrofit", callingMethod, line,
                                    constants, propsByEnv, knownAliases, calls);
                        }
                    }
                }

                // @FeignClient methods (Spring MVC annotations on Feign interface)
                if (type.isInterface() && (feignTarget != null || feignUrlExpr != null)) {
                    for (AnnotationExpr ann : method.getAnnotations()) {
                        String httpMethod = springMappingMethod(ann.getNameAsString());
                        if (httpMethod != null) {
                            String rawPath = annotationAttr(ann, "value");
                            if (rawPath == null) rawPath = annotationAttr(ann, "path");
                            if (rawPath == null) rawPath = "";
                            int line = method.getBegin().map(p -> p.line).orElse(1);
                            if (feignTarget != null && !feignTarget.isBlank() && !feignTarget.contains("${")) {
                                calls.add(new ClientCall(httpMethod, normalizePath(rawPath),
                                        ServiceRegistryService.normalizeServiceName(feignTarget), "*",
                                        "EXACT", 0.95, "spring-feign", callingMethod, line, null, null));
                            } else if (feignUrlExpr != null) {
                                emitCall(httpMethod, rawPath, feignUrlExpr, "spring-feign", callingMethod, line,
                                        constants, propsByEnv, knownAliases, calls);
                            }
                        }
                    }
                }

                // Local variable types & baseUrls inside method
                var localTypes = new LinkedHashMap<>(fieldTypes);
                var localValues = new LinkedHashMap<>(fieldValues);
                var localBaseUrls = new LinkedHashMap<>(clientBaseUrls);
                for (VariableDeclarator v : method.findAll(VariableDeclarator.class)) {
                    String tName = simpleTypeName(v.getType().asString());
                    if (HTTP_CLIENT_TYPES.contains(tName)) {
                        localTypes.put(v.getNameAsString(), tName);
                    }
                    v.getInitializer().ifPresent(init -> {
                        String baseUrl = findBaseUrlInChain(init, constants, localValues);
                        if (baseUrl != null) localBaseUrls.put(v.getNameAsString(), baseUrl);
                        String folded = foldExpression(init, constants, localValues);
                        if (folded != null) localValues.put(v.getNameAsString(), folded);
                    });
                }

                // Detect HTTP method calls in method body
                for (MethodCallExpr call : method.findAll(MethodCallExpr.class)) {
                    int line = call.getBegin().map(p -> p.line).orElse(1);
                    String name = call.getNameAsString();

                    // 1. RestTemplate: getForObject, getForEntity, postForObject, postForEntity, put, delete, patchForObject, exchange
                    if (isReceiverType(call, localTypes, "RestTemplate")) {
                        String httpMethod = restTemplateMethod(name, call);
                        if (httpMethod != null && !call.getArguments().isEmpty()) {
                            String urlExpr = foldExpression(call.getArgument(0), constants, localValues);
                            if (urlExpr != null) {
                                emitCall(httpMethod, urlExpr, null, "spring-rest-template", callingMethod, line,
                                        constants, propsByEnv, knownAliases, calls);
                            }
                        }
                    }

                    // 2. WebClient / RestClient: .uri(...) chained on .get()/.post()/.put()/.patch()/.delete()/.method(...)
                    if ("uri".equals(name) && !call.getArguments().isEmpty()) {
                        String receiverVar = rootReceiverName(call);
                        String clientType = receiverVar == null ? null : localTypes.get(receiverVar);
                        if (clientType != null && (clientType.startsWith("WebClient") || clientType.startsWith("RestClient"))) {
                            String httpMethod = findHttpMethodInChain(call);
                            if (httpMethod != null) {
                                String uriExpr = foldExpression(call.getArgument(0), constants, localValues);
                                String baseUrl = localBaseUrls.get(receiverVar);
                                if (uriExpr != null) {
                                    String fw = clientType.startsWith("RestClient") ? "spring-rest-client" : "spring-webclient";
                                    emitCall(httpMethod, uriExpr, baseUrl, fw, callingMethod, line,
                                            constants, propsByEnv, knownAliases, calls);
                                }
                            }
                        }
                    }

                    // 3. OkHttp Request.Builder().url(...)
                    if ("url".equals(name) && !call.getArguments().isEmpty() && isOkHttpRequestBuilder(call)) {
                        String urlExpr = foldExpression(call.getArgument(0), constants, localValues);
                        String httpMethod = findOkHttpMethodInChain(call);
                        if (urlExpr != null) {
                            emitCall(httpMethod, urlExpr, null, "okhttp", callingMethod, line,
                                    constants, propsByEnv, knownAliases, calls);
                        }
                    }

                    // 4. Apache HttpClient ClassicRequestBuilder.get/post/put/delete/patch(url)
                    if (call.getScope().map(s -> s.toString().endsWith("ClassicRequestBuilder")).orElse(false)
                            && Set.of("get", "post", "put", "delete", "patch").contains(name)
                            && !call.getArguments().isEmpty()) {
                        String urlExpr = foldExpression(call.getArgument(0), constants, localValues);
                        if (urlExpr != null) {
                            emitCall(name.toUpperCase(Locale.ROOT), urlExpr, null, "apache-httpclient",
                                    callingMethod, line, constants, propsByEnv, knownAliases, calls);
                        }
                    }
                }

                // 5. Apache HttpClient: new HttpGet(url), new HttpPost(url), etc.
                for (ObjectCreationExpr creation : method.findAll(ObjectCreationExpr.class)) {
                    String typeName = simpleTypeName(creation.getTypeAsString());
                    String httpMethod = switch (typeName) {
                        case "HttpGet" -> "GET";
                        case "HttpPost" -> "POST";
                        case "HttpPut" -> "PUT";
                        case "HttpDelete" -> "DELETE";
                        case "HttpPatch" -> "PATCH";
                        default -> null;
                    };
                    if (httpMethod != null && !creation.getArguments().isEmpty()) {
                        int line = creation.getBegin().map(p -> p.line).orElse(1);
                        String urlExpr = foldExpression(creation.getArgument(0), constants, localValues);
                        if (urlExpr != null) {
                            emitCall(httpMethod, urlExpr, null, "apache-httpclient", callingMethod, line,
                                    constants, propsByEnv, knownAliases, calls);
                        }
                    }
                }
            }
        }
        return calls;
    }

    private static void emitCall(
            String httpMethod,
            String urlOrPathExpr,
            String baseUrlExpr,
            String framework,
            String callingMethod,
            int line,
            Map<String, String> constants,
            Map<String, Map<String, String>> propsByEnv,
            List<ServiceRegistryService.ServiceAlias> knownAliases,
            List<ClientCall> out) {
        // Try resolving across each known environment (plus "*")
        boolean emittedForEnv = false;
        for (var envEntry : propsByEnv.entrySet()) {
            String env = envEntry.getKey();
            Map<String, String> envProps = envEntry.getValue();

            String resolvedBase = baseUrlExpr == null ? null : resolveWithEnv(baseUrlExpr, constants, envProps);
            String resolvedUrl = resolveWithEnv(urlOrPathExpr, constants, envProps);

            String combined = combineBaseAndPath(resolvedBase, resolvedUrl);
            String placeholderKey = extractPlaceholderKey(combined);
            if (placeholderKey == null && resolvedBase != null && resolvedBase.contains("${")) {
                placeholderKey = extractPlaceholderKey(resolvedBase);
            }

            Optional<String> targetService = Optional.empty();
            if (resolvedBase != null && !resolvedBase.contains("${")) {
                targetService = ServiceRegistryService.resolveTargetServiceFromUrl(resolvedBase, null, knownAliases);
            }
            if (targetService.isEmpty() && combined != null && combined.contains("://") && !combined.contains("${")) {
                targetService = ServiceRegistryService.resolveTargetServiceFromUrl(combined, null, knownAliases);
            }

            String path = extractNormalizedPath(combined != null ? combined : urlOrPathExpr);
            if (targetService.isPresent()) {
                out.add(new ClientCall(httpMethod, path, targetService.get(), env, "DERIVED", 0.85,
                        framework, callingMethod, line, null, resolvedBase));
                emittedForEnv = true;
            } else if ("*".equals(env)) {
                // Emit an INFERRED candidate when target service cannot be resolved; never present as confirmed.
                out.add(new ClientCall(httpMethod, path, "_", "*", "INFERRED", 0.45,
                        framework, callingMethod, line, placeholderKey, resolvedBase));
                emittedForEnv = true;
            }
        }
        if (!emittedForEnv) {
            out.add(new ClientCall(httpMethod, extractNormalizedPath(urlOrPathExpr), "_", "*", "INFERRED", 0.45,
                    framework, callingMethod, line, extractPlaceholderKey(urlOrPathExpr), null));
        }
    }

    private static String resolveWithEnv(String expr, Map<String, String> constants, Map<String, String> envProps) {
        if (expr == null) return null;
        var resolved = ContractValueResolver.resolveOrPlaceholder("\"" + expr + "\"", constants, envProps);
        if (resolved == null) return expr;
        String val = resolved.value();
        // Also expand inline ${key} occurrences inside a larger URL string like "${ledger.url}/entries"
        if (val.contains("${")) {
            var matcher = java.util.regex.Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}").matcher(val);
            var sb = new StringBuilder();
            while (matcher.find()) {
                String replacement = envProps.get(matcher.group(1));
                if (replacement == null || replacement.isBlank()) replacement = matcher.group(2);
                matcher.appendReplacement(sb, replacement != null ? java.util.regex.Matcher.quoteReplacement(replacement)
                        : java.util.regex.Matcher.quoteReplacement(matcher.group(0)));
            }
            matcher.appendTail(sb);
            val = sb.toString();
        }
        return val;
    }

    private static String combineBaseAndPath(String base, String path) {
        if (base == null || base.isBlank()) return path;
        if (path == null || path.isBlank()) return base;
        if (path.contains("://")) return path;
        return base.replaceFirst("/$", "") + "/" + path.replaceFirst("^/", "");
    }

    private static String extractNormalizedPath(String raw) {
        if (raw == null || raw.isBlank()) return "/";
        String candidate = raw.strip();
        if (candidate.contains("://")) {
            try {
                java.net.URI uri = java.net.URI.create(candidate);
                if (uri.getPath() != null && !uri.getPath().isBlank()) candidate = uri.getPath();
                else candidate = "/";
            } catch (IllegalArgumentException ignored) {
                int schemeEnd = candidate.indexOf("://") + 3;
                int slash = candidate.indexOf('/', schemeEnd);
                candidate = slash < 0 ? "/" : candidate.substring(slash);
            }
        }
        // Strip leading unresolved placeholder prefix like ${ledger.url}/entries/{}
        if (candidate.startsWith("${")) {
            int close = candidate.indexOf('}');
            if (close >= 0 && close + 1 < candidate.length()) {
                candidate = candidate.substring(close + 1);
            }
        }
        int q = candidate.indexOf('?');
        if (q >= 0) candidate = candidate.substring(0, q);
        if (!candidate.startsWith("/")) candidate = "/" + candidate;
        return normalizePath(candidate);
    }

    private static String normalizePath(String path) {
        String p = path.replaceAll("/+", "/");
        if (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return p.replaceAll("\\{[^/]+}", "{}").replaceAll("/[0-9]+(?=/|$)", "/{}");
    }

    private static String extractPlaceholderKey(String value) {
        if (value == null) return null;
        var m = java.util.regex.Pattern.compile("\\$\\{([^}:]+)").matcher(value);
        return m.find() ? m.group(1) : null;
    }

    private static String foldExpression(Expression expr, Map<String, String> constants, Map<String, String> locals) {
        if (expr == null) return null;
        if (expr instanceof StringLiteralExpr lit) return lit.getValue();
        if (expr instanceof NameExpr name) {
            String id = name.getNameAsString();
            if (locals.containsKey(id)) return locals.get(id);
            if (constants.containsKey(id)) return constants.get(id);
            return "{}";
        }
        if (expr instanceof BinaryExpr bin && bin.getOperator() == BinaryExpr.Operator.PLUS) {
            String left = foldExpression(bin.getLeft(), constants, locals);
            String right = foldExpression(bin.getRight(), constants, locals);
            if (left == null && right == null) return null;
            return (left == null ? "{}" : left) + (right == null ? "{}" : right);
        }
        if (expr instanceof MethodCallExpr call && "toUriString".equals(call.getNameAsString()) && call.getScope().isPresent()) {
            return foldUriBuilder(call.getScope().get(), constants, locals);
        }
        if (expr instanceof MethodCallExpr call && ("path".equals(call.getNameAsString()) || "fromPath".equals(call.getNameAsString()))) {
            return foldUriBuilder(call, constants, locals);
        }
        return null;
    }

    private static String foldUriBuilder(Expression expr, Map<String, String> constants, Map<String, String> locals) {
        if (!(expr instanceof MethodCallExpr call)) return foldExpression(expr, constants, locals);
        String prefix = call.getScope().map(s -> foldUriBuilder(s, constants, locals)).orElse("");
        if (("path".equals(call.getNameAsString()) || "fromPath".equals(call.getNameAsString())
                || "fromHttpUrl".equals(call.getNameAsString())) && !call.getArguments().isEmpty()) {
            String part = foldExpression(call.getArgument(0), constants, locals);
            return (prefix == null ? "" : prefix) + (part == null ? "" : part);
        }
        return prefix;
    }

    private static String findBaseUrlInChain(Expression expr, Map<String, String> constants, Map<String, String> locals) {
        if (!(expr instanceof MethodCallExpr call)) return null;
        if ("baseUrl".equals(call.getNameAsString()) && !call.getArguments().isEmpty()) {
            return foldExpression(call.getArgument(0), constants, locals);
        }
        return call.getScope().map(s -> findBaseUrlInChain(s, constants, locals)).orElse(null);
    }

    private static boolean isReceiverType(MethodCallExpr call, Map<String, String> localTypes, String targetType) {
        return call.getScope()
                .filter(NameExpr.class::isInstance)
                .map(s -> localTypes.get(((NameExpr) s).getNameAsString()))
                .map(t -> t.equals(targetType))
                .orElse(false);
    }

    private static String rootReceiverName(MethodCallExpr call) {
        Expression scope = call.getScope().orElse(null);
        while (scope instanceof MethodCallExpr parent) {
            scope = parent.getScope().orElse(null);
        }
        return scope instanceof NameExpr name ? name.getNameAsString() : null;
    }

    private static String findHttpMethodInChain(MethodCallExpr uriCall) {
        Expression scope = uriCall.getScope().orElse(null);
        while (scope instanceof MethodCallExpr parent) {
            String m = parent.getNameAsString();
            if (Set.of("get", "post", "put", "patch", "delete", "head", "options").contains(m)) {
                return m.toUpperCase(Locale.ROOT);
            }
            if ("method".equals(m) && !parent.getArguments().isEmpty()) {
                String arg = parent.getArgument(0).toString().toUpperCase(Locale.ROOT);
                for (String verb : List.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS")) {
                    if (arg.contains(verb)) return verb;
                }
            }
            scope = parent.getScope().orElse(null);
        }
        return null;
    }

    private static boolean isOkHttpRequestBuilder(MethodCallExpr urlCall) {
        Expression scope = urlCall.getScope().orElse(null);
        while (scope instanceof MethodCallExpr parent) {
            scope = parent.getScope().orElse(null);
        }
        return scope instanceof ObjectCreationExpr oce && oce.getTypeAsString().endsWith("Request.Builder");
    }

    private static String findOkHttpMethodInChain(MethodCallExpr urlCall) {
        var parent = urlCall.getParentNode().orElse(null);
        while (parent instanceof MethodCallExpr mce) {
            String m = mce.getNameAsString();
            if (Set.of("get", "post", "put", "patch", "delete", "head").contains(m)) {
                return m.toUpperCase(Locale.ROOT);
            }
            parent = mce.getParentNode().orElse(null);
        }
        return "GET";
    }

    private static String restTemplateMethod(String methodName, MethodCallExpr call) {
        return switch (methodName) {
            case "getForObject", "getForEntity" -> "GET";
            case "postForObject", "postForEntity" -> "POST";
            case "put" -> "PUT";
            case "delete" -> "DELETE";
            case "patchForObject" -> "PATCH";
            case "exchange" -> {
                if (call.getArguments().size() >= 2) {
                    String arg = call.getArgument(1).toString().toUpperCase(Locale.ROOT);
                    for (String verb : List.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS")) {
                        if (arg.contains(verb)) yield verb;
                    }
                }
                yield "GET";
            }
            default -> null;
        };
    }

    private static String springMappingMethod(String annName) {
        return switch (annName) {
            case "GetMapping" -> "GET";
            case "PostMapping" -> "POST";
            case "PutMapping" -> "PUT";
            case "PatchMapping" -> "PATCH";
            case "DeleteMapping" -> "DELETE";
            default -> null;
        };
    }

    private static String extractValuePlaceholder(List<AnnotationExpr> annotations) {
        for (AnnotationExpr ann : annotations) {
            if (ann.getNameAsString().endsWith("Value")) {
                String val = annotationAttr(ann, "value");
                if (val != null) {
                    var m = java.util.regex.Pattern.compile("\\$\\{([^}:]+)").matcher(val);
                    if (m.find()) return m.group(1);
                }
            }
        }
        return null;
    }

    private static String annotationAttr(AnnotationExpr ann, String attrName) {
        if (ann instanceof SingleMemberAnnotationExpr sm && ("value".equals(attrName) || "name".equals(attrName))) {
            return stripQuotes(sm.getMemberValue().toString());
        }
        if (ann instanceof NormalAnnotationExpr nm) {
            for (var pair : nm.getPairs()) {
                if (pair.getNameAsString().equals(attrName)) {
                    return stripQuotes(pair.getValue().toString());
                }
            }
        }
        return null;
    }

    private static String stripQuotes(String s) {
        String t = s.strip();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) return t.substring(1, t.length() - 1);
        return t;
    }

    private static String simpleTypeName(String raw) {
        int lt = raw.indexOf('<');
        String base = lt >= 0 ? raw.substring(0, lt) : raw;
        int dot = base.lastIndexOf('.');
        if (base.endsWith(".Builder")) {
            int prevDot = base.lastIndexOf('.', dot - 1);
            return prevDot >= 0 ? base.substring(prevDot + 1) : base;
        }
        return dot >= 0 ? base.substring(dot + 1) : base;
    }
}

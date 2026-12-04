package com.wynk.codecontext.index;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses scip-java symbol identities into canonical declaring-type and method signatures
 * compatible with the existing AST semantic model. Local and non-Java symbols remain
 * unresolved rather than being inventively rewritten.
 */
final class ScipJavaSymbol {
    private static final Pattern JAVA = Pattern.compile(
            "^scip-java\\s+maven\\s+\\S+\\s+\\S+\\s+((?:`[^`]+`/)+)`([^`]+)`(?:#`([^`]+)`\\(([^)]*)\\)\\.?)?");

    private ScipJavaSymbol() {}

    static Optional<Canonical> parse(String symbol) {
        if (symbol == null || symbol.isBlank() || symbol.startsWith("local ") || symbol.contains(":local ")) {
            return Optional.empty();
        }
        Matcher match = JAVA.matcher(symbol);
        if (!match.matches()) return Optional.empty();
        String packagePath = match.group(1).replace("`", "").replace("/", ".");
        if (packagePath.endsWith(".")) packagePath = packagePath.substring(0, packagePath.length() - 1);
        String typeName = match.group(2).replace('/', '.');
        String declaringType = packagePath.isBlank() ? typeName : packagePath + "." + typeName;
        String method = match.group(3);
        if (method == null) {
            return Optional.of(new Canonical(declaringType, declaringType, null, "TYPE"));
        }
        List<String> parameters = descriptors(match.group(4));
        String signature = method + "(" + String.join(",", parameters) + ")";
        String kind = "<init>".equals(method) ? "CONSTRUCTOR" : "METHOD";
        return Optional.of(new Canonical(declaringType + "#" + signature, declaringType, signature, kind));
    }

    private static List<String> descriptors(String body) {
        List<String> parameters = new ArrayList<>();
        if (body == null || body.isBlank()) return parameters;
        Matcher piece = Pattern.compile("`([^`]+)`(\\[\\])*").matcher(body);
        while (piece.find()) {
            String type = piece.group(1).replace('/', '.');
            int arrays = piece.group(2) == null ? 0 : piece.group(2).length() / 2;
            parameters.add(type + "[]".repeat(arrays));
        }
        return parameters;
    }

    /** SCIP role bit for Definition (SymbolRole.Definition = 0x1). */
    static boolean isDefinition(int roles) {
        return (roles & 0x1) != 0;
    }

    /** Reference-like roles exclude pure definitions. */
    static boolean isReference(int roles) {
        return !isDefinition(roles) || (roles & ~0x1) != 0;
    }

    record Canonical(String symbolKey, String declaringType, String signature, String kind) {
        String display() {
            return signature == null ? declaringType : declaringType + "#" + signature;
        }

        boolean methodLike() {
            return signature != null && ("METHOD".equals(kind) || "CONSTRUCTOR".equals(kind));
        }
    }

    static String normalizePath(String path) {
        return path == null ? "" : path.replace('\\', '/');
    }

    /** Convert a 0-based SCIP line to the 1-based AST call-site line convention. */
    static int astLine(int scipLine) {
        return Math.max(1, scipLine + 1);
    }

    static String analyzerLabel() {
        return "scip-java-" + ScipArtifact.TOOL_VERSION.toLowerCase(Locale.ROOT);
    }
}

package com.wynk.codecontext.port.contract.compat;

import com.wynk.codecontext.port.git.ProcessRunner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the pinned oasdiff CLI against commit-pinned OpenAPI documents.
 * Self-contained specs and repository-relative split specs are supported.
 * Absolute, remote, cyclic and path-escaping references are rejected.
 */
public final class OpenApiDiff {
    private static final int MAX_BYTES = 1_048_576;
    private static final int MAX_FILES = 64;
    private static final int MAX_REF_DEPTH = 32;

    @FunctionalInterface
    public interface SnapshotFiles {
        /** Returns UTF-8 file content for a repository-relative path, or null when absent. */
        String read(String repositoryRelativePath) throws IOException;
    }

    private OpenApiDiff() {}

    public static Map<String,Object> compare(String executable,String sha256,JsonMapper json,String before,String after,
                                              int offset) throws Exception {
        return compare(executable,sha256,json,ignored -> before,ignored -> after,"document.yaml",offset);
    }

    public static Map<String,Object> compare(String executable,String sha256,JsonMapper json,
                                              SnapshotFiles beforeFiles,SnapshotFiles afterFiles,
                                              String entryPath,int offset) throws Exception {
        if(executable==null||executable.isBlank())return Map.of("status","OASDIFF_UNAVAILABLE");
        if(sha256==null||!sha256.matches("[a-f0-9]{64}"))throw new IllegalStateException("oasdiff executable checksum is required");
        if(entryPath==null||entryPath.isBlank()||entryPath.length()>4096||entryPath.contains("\0"))
            throw new IllegalArgumentException("OpenAPI path must identify a YAML or JSON document");
        String entry=normalize(entryPath);
        if(!safeRelative(entry))throw new IllegalArgumentException("OpenAPI path escapes the repository snapshot");
        Path tool=Path.of(executable);
        if(!tool.isAbsolute()||!Files.isRegularFile(tool)||!Files.isExecutable(tool)||Files.size(tool)>100*1024*1024)
            throw new IllegalStateException("oasdiff executable is invalid");
        var digest=MessageDigest.getInstance("SHA-256");
        try(var input=new java.security.DigestInputStream(Files.newInputStream(tool),digest)) {
            if(input.transferTo(java.io.OutputStream.nullOutputStream())>100*1024*1024)
                throw new IllegalStateException("oasdiff executable exceeds the size limit");
        }
        String actual=HexFormat.of().formatHex(digest.digest());
        if(!actual.equals(sha256))throw new IllegalStateException("oasdiff executable checksum mismatch");

        Path dir=Files.createTempDirectory("ccp-oasdiff-");
        try {
            Path beforeRoot=dir.resolve("before");
            Path afterRoot=dir.resolve("after");
            Files.createDirectories(beforeRoot);
            Files.createDirectories(afterRoot);
            var beforeBundle=materialize(json,beforeFiles,beforeRoot,entry);
            if(beforeBundle.status()!=null)return status(beforeBundle.status(),actual);
            var afterBundle=materialize(json,afterFiles,afterRoot,entry);
            if(afterBundle.status()!=null)return status(afterBundle.status(),actual);
            // Absolute entry paths keep each revision's relative $ref tree isolated.
            var result=ProcessRunner.runResult(List.of(tool.toString(),"breaking",
                    beforeBundle.entryFile().toString(),afterBundle.entryFile().toString(),
                    "--allow-external-refs=false","--format","json","--fail-on","ERR"),dir,5,Map.of());
            if(result.exitCode()!=0&&result.exitCode()!=1)throw new IOException("oasdiff did not complete comparison");
            JsonNode parsed;
            try {parsed=result.output().isBlank()?json.createArrayNode():json.readTree(result.output());}
            catch(RuntimeException failure) {throw new IOException("oasdiff returned an invalid comparison report");}
            if(!parsed.isArray()&&!parsed.isNull())throw new IOException("unexpected oasdiff report shape");
            int size=parsed.size();
            int from=Math.min(offset,size),end=(int)Math.min((long)from+100,size);
            var page=new java.util.ArrayList<JsonNode>(end-from);
            for(int i=from;i<end;i++)page.add(parsed.get(i));
            var response=new java.util.LinkedHashMap<String,Object>();
            response.put("engine","oasdiff");response.put("engineSha256",actual);
            response.put("status",result.exitCode()==1?"BREAKING_CHANGES_REPORTED":"COMPARISON_COMPLETE");
            response.put("referenceMode",beforeBundle.files()<=1&&afterBundle.files()<=1?"SELF_CONTAINED":"SPLIT_SPEC_SNAPSHOT");
            response.put("beforeFiles",beforeBundle.files());response.put("afterFiles",afterBundle.files());
            response.put("changes",page);response.put("truncated",end<size);
            if(end<size)response.put("nextOffset",end);
            return response;
        } finally {
            try(var paths=Files.walk(dir)) {
                for(var path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);
            }
        }
    }

    private static Map<String,Object> status(String status,String engineSha) {
        return Map.of("status",status,"engine","oasdiff","engineSha256",engineSha);
    }

    private static Bundle materialize(JsonMapper json,SnapshotFiles files,Path root,String entry) throws Exception {
        String content=files.read(entry);
        if(content==null)return new Bundle("OPENAPI_ENTRY_UNAVAILABLE",null,0);
        if(content.length()>MAX_BYTES)return new Bundle("OPENAPI_DOCUMENT_TOO_LARGE",null,0);
        JsonNode document=document(json,content);
        Set<String> required=new LinkedHashSet<>();
        required.add(entry);
        String collectStatus=collectRelativeRefs(json,files,entry,document,required,new HashSet<>(),0);
        if(collectStatus!=null)return new Bundle(collectStatus,null,0);
        if(required.size()>MAX_FILES)return new Bundle("OPENAPI_REFERENCE_LIMIT_EXCEEDED",null,0);
        long total=0;
        for(String path:required) {
            String body=path.equals(entry)?content:files.read(path);
            if(body==null)return new Bundle("OPENAPI_REFERENCE_UNAVAILABLE",null,0);
            total+=body.length();
            if(total>MAX_BYTES*2L)return new Bundle("OPENAPI_BUNDLE_TOO_LARGE",null,0);
            if(!validate(document(json,body),0,true))
                return new Bundle("EXTERNAL_OR_UNSUPPORTED_REFERENCE",null,0);
            Path out=root.resolve(path).normalize();
            if(!out.startsWith(root))return new Bundle("OPENAPI_PATH_ESCAPE",null,0);
            Files.createDirectories(out.getParent());
            Files.writeString(out,body);
        }
        return new Bundle(null,root.resolve(entry).normalize(),required.size());
    }

    private static String collectRelativeRefs(JsonMapper json,SnapshotFiles files,String currentPath,JsonNode node,
                                              Set<String> required,Set<String> stack,int depth) throws Exception {
        if(depth>MAX_REF_DEPTH)return "OPENAPI_REFERENCE_DEPTH_EXCEEDED";
        if(node==null||node.isNull()||node.isMissingNode())return null;
        if(node.isObject()) {
            for(var property:node.properties()) {
                if("$ref".equals(property.getKey())||"$dynamicRef".equals(property.getKey())||"operationRef".equals(property.getKey())) {
                    if(!property.getValue().isString())return "EXTERNAL_OR_UNSUPPORTED_REFERENCE";
                    String ref=property.getValue().asText();
                    if(ref.startsWith("#"))continue;
                    if(ref.startsWith("http://")||ref.startsWith("https://")||ref.startsWith("file:")||ref.contains("://"))
                        return "EXTERNAL_OR_UNSUPPORTED_REFERENCE";
                    int hash=ref.indexOf('#');
                    String file=hash<0?ref:ref.substring(0,hash);
                    if(file.isBlank())continue;
                    String resolved=resolveSibling(currentPath,file);
                    if(resolved==null||!safeRelative(resolved))return "OPENAPI_PATH_ESCAPE";
                    if(!required.add(resolved))continue;
                    if(required.size()>MAX_FILES)return "OPENAPI_REFERENCE_LIMIT_EXCEEDED";
                    if(!stack.add(resolved))return "OPENAPI_REFERENCE_CYCLE";
                    String body=files.read(resolved);
                    if(body==null)return "OPENAPI_REFERENCE_UNAVAILABLE";
                    if(body.length()>MAX_BYTES)return "OPENAPI_DOCUMENT_TOO_LARGE";
                    String nested=collectRelativeRefs(json,files,resolved,document(json,body),required,stack,depth+1);
                    stack.remove(resolved);
                    if(nested!=null)return nested;
                } else {
                    String nested=collectRelativeRefs(json,files,currentPath,property.getValue(),required,stack,depth+1);
                    if(nested!=null)return nested;
                }
            }
        } else if(node.isArray()) {
            for(var child:node) {
                String nested=collectRelativeRefs(json,files,currentPath,child,required,stack,depth+1);
                if(nested!=null)return nested;
            }
        }
        return null;
    }

    private static String resolveSibling(String currentPath,String relative) {
        if(!safeRelative(relative)&&!relative.matches("[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*")) {
            // allow "./foo" style after normalization
        }
        Path base=Path.of(currentPath).getParent();
        Path resolved=(base==null?Path.of(relative):base.resolve(relative)).normalize();
        String value=resolved.toString().replace('\\','/');
        return safeRelative(value)?value:null;
    }

    private static boolean safeRelative(String path) {
        if(path==null||path.isBlank()||path.startsWith("/")||path.contains("\\")||path.contains("\0"))return false;
        if(path.contains(":"))return false;
        var parts=path.split("/");
        for(String part:parts) {
            if(part.isBlank()||".".equals(part)||"..".equals(part))return false;
        }
        return true;
    }

    private static String normalize(String path) {
        return path.replace('\\','/');
    }

    private static JsonNode document(JsonMapper json,String source) {
        if(source.stripLeading().startsWith("{"))return json.readTree(source);
        var options=new LoaderOptions();
        options.setMaxAliasesForCollections(0);
        options.setCodePointLimit(1_048_576);
        options.setNestingDepthLimit(64);
        options.setAllowDuplicateKeys(false);
        return json.valueToTree(new Yaml(new SafeConstructor(options)).load(source));
    }

    private static boolean validate(JsonNode node,int depth,boolean allowRelative) {
        if(depth>64)return false;
        if(node.isObject()) {
            for(var property:node.properties()) {
                String key=property.getKey();
                if(("$ref".equals(key)||"$dynamicRef".equals(key)||"operationRef".equals(key))) {
                    if(!property.getValue().isString())return false;
                    String ref=property.getValue().asText();
                    if(ref.startsWith("#"))continue;
                    if(!allowRelative)return false;
                    // Relative traversal is accepted here only after collectRelativeRefs has already
                    // proven the resolved path stays inside the snapshot. Still reject remotes.
                    if(ref.startsWith("http://")||ref.startsWith("https://")||ref.startsWith("file:")||ref.contains("://"))
                        return false;
                    int hash=ref.indexOf('#');
                    String file=hash<0?ref:ref.substring(0,hash);
                    if(!file.isBlank()&&(file.startsWith("/")||file.contains(":")))return false;
                    continue;
                }
                if("$id".equals(key)||"$schema".equals(key)||"$recursiveRef".equals(key))return false;
                if(!validate(property.getValue(),depth+1,allowRelative))return false;
            }
        } else if(node.isArray()) {
            for(var child:node)if(!validate(child,depth+1,allowRelative))return false;
        }
        return true;
    }

    private record Bundle(String status,Path entryFile,int files) {}
}

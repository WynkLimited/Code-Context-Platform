package com.wynk.codecontext.port.contract.compat;

import com.wynk.codecontext.port.git.ProcessRunner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Runs the pinned oasdiff CLI against commit-pinned, self-contained OpenAPI documents. */
public final class OpenApiDiff {
    private OpenApiDiff() {}

    public static Map<String,Object> compare(String executable,String sha256,JsonMapper json,String before,String after,
                                              int offset) throws Exception {
        if(executable==null||executable.isBlank())return Map.of("status","OASDIFF_UNAVAILABLE");
        if(sha256==null||!sha256.matches("[a-f0-9]{64}"))throw new IllegalStateException("oasdiff executable checksum is required");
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
        JsonNode oldDocument=document(json,before);
        JsonNode newDocument=document(json,after);
        if(!validate(oldDocument,0)||!validate(newDocument,0))
            return Map.of("status","EXTERNAL_OR_UNSUPPORTED_REFERENCE","engine","oasdiff");
        Path dir=Files.createTempDirectory("ccp-oasdiff-");
        try {
            Files.writeString(dir.resolve("before.json"),json.writeValueAsString(oldDocument));
            Files.writeString(dir.resolve("after.json"),json.writeValueAsString(newDocument));
            var result=ProcessRunner.runResult(List.of(tool.toString(),"breaking","before.json","after.json",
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
            response.put("changes",page);response.put("truncated",end<size);
            if(end<size)response.put("nextOffset",end);
            return response;
        } finally {
            try(var paths=Files.walk(dir)) {
                for(var path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);
            }
        }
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

    private static boolean validate(JsonNode node,int depth) {
        if(depth>64)return false;
        if(node.isObject()) {
            for(var property:node.properties()) {
                String key=property.getKey();
                if(("$ref".equals(key)||"$dynamicRef".equals(key)||"operationRef".equals(key))
                        &&(!property.getValue().isString()||!property.getValue().asText().startsWith("#")))return false;
                if("$id".equals(key)||"$schema".equals(key)||"$recursiveRef".equals(key))return false;
                if(!validate(property.getValue(),depth+1))return false;
            }
        } else if(node.isArray()) {
            for(var child:node)if(!validate(child,depth+1))return false;
        }
        return true;
    }
}

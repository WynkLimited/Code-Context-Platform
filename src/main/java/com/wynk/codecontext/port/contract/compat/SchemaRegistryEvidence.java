package com.wynk.codecontext.port.contract.compat;

import com.wynk.codecontext.security.OutboundUrlGuard;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads explicit subject versions from an operator-approved Confluent-compatible registry. */
public final class SchemaRegistryEvidence {
    private SchemaRegistryEvidence() {}

    public static Map<String,Object> read(JsonMapper json,String endpoint,String allowedHosts,String bindings,
            String authorization,String repository,String subject,int before,int after) throws Exception {
        if(endpoint==null||endpoint.isBlank())return Map.of("status","SCHEMA_REGISTRY_UNAVAILABLE");
        if(subject==null||!subject.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,199}")||before<1||after<1)
            throw new IllegalArgumentException("an explicit subject and positive registry versions are required");
        JsonNode scoped=json.readTree(bindings).path(repository);
        var subjects=new java.util.HashSet<String>();
        if(scoped.isArray())for(var candidate:scoped)subjects.add(candidate.asText());
        if(!subjects.contains(subject))throw new SecurityException("schema registry subject is unavailable for this repository");
        List<String> hosts=List.of(allowedHosts.split(","));
        URI base=OutboundUrlGuard.requireAllowlistedHttps(endpoint,hosts,InetAddress::getAllByName);
        String root=base.toString().replaceAll("/+$","");
        var first=version(json,hosts,root,authorization,subject,before,subjects);
        var second=before==after?first:version(json,hosts,root,authorization,subject,after,subjects);
        JsonNode policy=get(json,hosts,root+"/config/"+subject,authorization);
        String policyScope="SUBJECT";
        if(policy.isMissingNode()) {
            policy=get(json,hosts,root+"/config",authorization);
            policyScope="GLOBAL";
        }
        var evidence=new java.util.LinkedHashMap<String,Object>();
        evidence.put("status","EVIDENCE_AVAILABLE");
        evidence.put("subject",subject);
        evidence.put("before",first);
        evidence.put("after",second);
        evidence.put("currentPolicy",policy.path("compatibilityLevel").asText("UNKNOWN"));
        evidence.put("policyScope",policyScope);
        evidence.put("retrievedAt",Instant.now().toString());
        try {
            evidence.put("compatibility",evaluate(json,hosts,root,authorization,subject,first,second));
        } catch(Exception failure) {
            evidence.put("compatibility",Map.of(
                    "status","EVALUATION_UNAVAILABLE",
                    "historicalPolicy","UNKNOWN_NOT_INFERRED_FROM_LIVE_CONFIG",
                    "error",failure.getClass().getSimpleName()));
        }
        return evidence;
    }

    /**
     * Non-mutating compatibility checks against explicit versions. Distinguishes the registry's
     * currently reported policy from evaluations under requested modes. Historical policy is not
     * inferred from the live config endpoint.
     */
    static Map<String,Object> evaluate(JsonMapper json,List<String> hosts,String root,String authorization,
            String subject,Map<String,Object> before,Map<String,Object> after) throws Exception {
        int beforeVersion=(Integer)before.get("version");
        int afterVersion=(Integer)after.get("version");
        String afterSchema=fetchSchema(json,hosts,root,authorization,subject,afterVersion);
        String beforeSchema=fetchSchema(json,hosts,root,authorization,subject,beforeVersion);
        String afterType=String.valueOf(after.get("schemaType"));
        String beforeType=String.valueOf(before.get("schemaType"));
        var modes=List.of("BACKWARD","FORWARD","FULL","BACKWARD_TRANSITIVE","FORWARD_TRANSITIVE","FULL_TRANSITIVE");
        var results=new java.util.LinkedHashMap<String,Object>();
        for(String mode:modes) {
            boolean forwardCompatible=check(json,hosts,root,authorization,subject,beforeVersion,afterSchema,afterType,mode);
            boolean reverseCompatible=check(json,hosts,root,authorization,subject,afterVersion,beforeSchema,beforeType,mode);
            results.put(mode,modeResult(forwardCompatible,reverseCompatible));
        }
        return evaluationResult(results);
    }

    static Map<String,Object> modeResult(boolean afterAgainstBefore,boolean beforeAgainstAfter) {
        return Map.of(
                "afterAgainstBefore",afterAgainstBefore,
                "beforeAgainstAfter",beforeAgainstAfter,
                "source","SCHEMA_REGISTRY_COMPATIBILITY_API",
                "mutatesRegistry",false);
    }

    static Map<String,Object> evaluationResult(Map<String,Object> evaluatedModes) {
        return Map.of(
                "evaluatedModes",evaluatedModes,
                "historicalPolicy","UNKNOWN_NOT_INFERRED_FROM_LIVE_CONFIG",
                "note","currentPolicy is live registry configuration and may differ from the policy that applied historically");
    }

    private static String fetchSchema(JsonMapper json,List<String> hosts,String root,String authorization,
            String subject,int version) throws Exception {
        var response=get(json,hosts,root+"/subjects/"+subject+"/versions/"+version,authorization);
        String schema=response.path("schema").asText("");
        if(schema.isEmpty())throw new IOException("schema registry version body is unavailable");
        return schema;
    }

    private static boolean check(JsonMapper json,List<String> hosts,String root,String authorization,
            String subject,int againstVersion,String schema,String schemaType,String mode) throws Exception {
        URI uri=OutboundUrlGuard.requireAllowlistedHttpsWithQuery(
                root+"/compatibility/subjects/"+subject+"/versions/"+againstVersion,
                "verbose=true",
                hosts,InetAddress::getAllByName);
        var request=(HttpsURLConnection)uri.toURL().openConnection(Proxy.NO_PROXY);
        request.setRequestMethod("POST");
        request.setConnectTimeout(2_000);
        request.setReadTimeout(2_000);
        request.setInstanceFollowRedirects(false);
        request.setDoOutput(true);
        request.setRequestProperty("Accept","application/vnd.schemaregistry.v1+json");
        request.setRequestProperty("Content-Type","application/vnd.schemaregistry.v1+json");
        if(authorization!=null&&!authorization.isBlank())request.setRequestProperty("Authorization",authorization);
        // Compatibility level override is advisory; registries that ignore it still return is_compatible.
        var body=json.writeValueAsBytes(Map.of(
                "schema",schema,
                "schemaType",schemaType,
                "compatibility",mode));
        try {
            try(var out=request.getOutputStream()) {out.write(body);}
            int status=request.getResponseCode();
            if(status!=200)throw new IOException("schema registry compatibility evaluation unavailable");
            try(var stream=request.getInputStream()) {
                byte[] bytes=stream.readNBytes(1_048_577);
                if(bytes.length>1_048_576)throw new IOException("schema registry compatibility response exceeds the limit");
                return json.readTree(bytes).path("is_compatible").asBoolean(false);
            }
        } finally {
            request.disconnect();
        }
    }

    private static Map<String,Object> version(JsonMapper json,List<String> hosts,String root,String authorization,
            String subject,int version,java.util.Set<String> allowedSubjects) throws Exception {
        var response=get(json,hosts,root+"/subjects/"+subject+"/versions/"+version,authorization);
        String schema=response.path("schema").asText("");
        String type=response.path("schemaType").asText("AVRO");
        if(!subject.equals(response.path("subject").asText())||response.path("version").asInt()!=version||
                response.path("id").asInt()<0||schema.isEmpty()||!List.of("AVRO","PROTOBUF","JSON").contains(type))
            throw new IOException("schema registry version evidence is unavailable");
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(schema.getBytes(StandardCharsets.UTF_8)));
        var references=new java.util.ArrayList<Map<String,Object>>();
        boolean referencesComplete=true;
        for(var reference:response.path("references")) {
            if(!allowedSubjects.contains(reference.path("subject").asText())) {
                referencesComplete=false;
                continue;
            }
            if(references.size()>=64)throw new IOException("registry reference limit exceeded");
            references.add(Map.of("name",reference.path("name").asText(),"subject",reference.path("subject").asText(),
                    "version",reference.path("version").asInt()));
        }
        return Map.of("version",version,"schemaId",response.path("id").asInt(),"schemaType",type,
                "schemaSha256",digest,"references",references,"referencesComplete",referencesComplete);
    }

    private static JsonNode get(JsonMapper json,List<String> hosts,String url,String authorization)throws IOException {
        URI uri=OutboundUrlGuard.requireAllowlistedHttps(url,hosts,InetAddress::getAllByName);
        var request=(HttpsURLConnection)uri.toURL().openConnection(Proxy.NO_PROXY);
        request.setRequestMethod("GET");
        request.setConnectTimeout(2_000);
        request.setReadTimeout(2_000);
        request.setInstanceFollowRedirects(false);
        request.setRequestProperty("Accept","application/vnd.schemaregistry.v1+json");
        if(authorization!=null&&!authorization.isBlank())request.setRequestProperty("Authorization",authorization);
        try {
            int status=request.getResponseCode();
            if(status==404)return tools.jackson.databind.node.MissingNode.getInstance();
            if(status!=200)throw new IOException("schema registry evidence unavailable");
            try(var stream=request.getInputStream()) {
                byte[] bytes=stream.readNBytes(1_048_577);
                if(bytes.length>1_048_576)throw new IOException("schema registry response exceeds the evidence limit");
                return json.readTree(bytes);
            }
        } finally {
            request.disconnect();
        }
    }
}

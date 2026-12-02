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
        return Map.of("status","EVIDENCE_AVAILABLE","subject",subject,"before",first,"after",second,
                "currentPolicy",policy.path("compatibilityLevel").asText("UNKNOWN"),
                "policyScope",policyScope,"retrievedAt",Instant.now().toString());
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

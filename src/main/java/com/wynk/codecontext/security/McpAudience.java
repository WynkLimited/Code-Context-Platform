package com.wynk.codecontext.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** Verifies audience-bound JWT access tokens using an operator-provisioned public JWKS. */
final class McpAudience {
    private final String endpoint;
    private final String issuer;
    private final String audience;
    private final Map<String,RSASSAVerifier> keys;
    private final Clock clock;

    private McpAudience(String endpoint,String issuer,String audience,Map<String,RSASSAVerifier> keys,Clock clock) {
        this.endpoint=endpoint;
        this.issuer=issuer;
        this.audience=audience;
        this.keys=Map.copyOf(keys);
        this.clock=clock;
    }

    static McpAudience load(String endpoint,String issuer,String audience,String keyFile,Clock clock) {
        if(issuer.isBlank()&&audience.isBlank()&&keyFile.isBlank())return null;
        if(issuer.isBlank()||audience.isBlank()||keyFile.isBlank()||!endpoint.startsWith("/"))
            throw new IllegalStateException("MCP audience authentication requires endpoint, issuer, audience and public JWKS");
        try(var input=Files.newInputStream(Path.of(keyFile))) {
            byte[] json=input.readNBytes(65_537);
            if(json.length>65_536)throw new IllegalArgumentException("MCP public JWKS is too large");
            var jwks=JWKSet.parse(new String(json,java.nio.charset.StandardCharsets.UTF_8));
            var verifiers=new LinkedHashMap<String,RSASSAVerifier>();
            for(var key:jwks.getKeys()) {
                if(!(key instanceof RSAKey rsa)||rsa.isPrivate()||rsa.size()<2048||rsa.getKeyID()==null
                        ||rsa.getKeyUse()!=null&&!KeyUse.SIGNATURE.equals(rsa.getKeyUse())
                        ||rsa.getAlgorithm()!=null&&!JWSAlgorithm.RS256.equals(rsa.getAlgorithm()))
                    throw new IllegalArgumentException("MCP JWKS requires public RSA signing keys with key IDs");
                if(verifiers.putIfAbsent(rsa.getKeyID(),new RSASSAVerifier(rsa))!=null)
                    throw new IllegalArgumentException("duplicate MCP signing key ID");
            }
            if(verifiers.isEmpty()||verifiers.size()>16)throw new IllegalArgumentException("invalid MCP signing key count");
            return new McpAudience(endpoint,issuer,audience,verifiers,clock);
        } catch(Exception failure) {
            throw new IllegalStateException("could not load MCP public signing keys",failure);
        }
    }

    boolean matches(String requestUri,String contextPath) {
        return requestUri.equals(contextPath+endpoint)||requestUri.equals(contextPath+endpoint+"/");
    }

    String team(String authorization) {
        if(authorization==null||!authorization.regionMatches(true,0,"Bearer ",0,7)||authorization.length()>8192)return null;
        try {
            var jwt=SignedJWT.parse(authorization.substring(7));
            var header=jwt.getHeader();
            if(!JWSAlgorithm.RS256.equals(header.getAlgorithm())||header.getType()==null
                    ||!"at+jwt".equalsIgnoreCase(header.getType().toString())||header.getKeyID()==null)return null;
            var verifier=keys.get(header.getKeyID());
            if(verifier==null||!jwt.verify(verifier))return null;
            var claims=jwt.getJWTClaimsSet();
            var now=clock.instant();
            if(!issuer.equals(claims.getIssuer())||!claims.getAudience().equals(java.util.List.of(audience))
                    ||claims.getSubject()==null||claims.getSubject().isBlank()
                    ||claims.getExpirationTime()==null||claims.getIssueTime()==null)return null;
            var exp=claims.getExpirationTime().toInstant();
            var issued=claims.getIssueTime().toInstant();
            if(!exp.isAfter(now)||!exp.isAfter(issued)||issued.isAfter(now.plusSeconds(30))
                    ||Duration.between(issued,exp).compareTo(Duration.ofMinutes(15))>0
                    ||claims.getNotBeforeTime()!=null&&claims.getNotBeforeTime().toInstant().isAfter(now))return null;
            String team=claims.getStringClaim("team");
            return team!=null&&team.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}")?team:null;
        } catch(java.text.ParseException|com.nimbusds.jose.JOSEException invalid) {
            return null;
        }
    }
}

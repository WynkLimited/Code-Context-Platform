package com.wynk.codecontext.security;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class McpAudienceTest {
    @TempDir Path temp;
    private static final String ISSUER="https://issuer.example";
    private static final Instant NOW=Instant.parse("2026-12-02T10:00:00Z");

    @Test void verifiesOnlyShortLivedAccessTokensForTheConfiguredAudience() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("current").generate();
        var publicKeys=Files.writeString(temp.resolve("jwks.json"),new JWKSet(key.toPublicJWK()).toString());
        var verifier=McpAudience.load("/mcp",ISSUER,"context",publicKeys.toString(),Clock.fixed(NOW,ZoneOffset.UTC));
        assertTrue(verifier.matches("/prefix/mcp","/prefix"));
        assertFalse(verifier.matches("/api/status",""));
        assertEquals("team-a",verifier.team(token(key,"context",NOW.plusSeconds(180),"at+jwt")));
        assertNull(verifier.team(token(key,"different",NOW.plusSeconds(180),"at+jwt")));
        assertNull(verifier.team(token(key,"context",NOW.minusSeconds(1),"at+jwt")));
        assertNull(verifier.team(token(key,"context",NOW.plusSeconds(180),"JWT")));
        var properties=new com.wynk.codecontext.config.CodeContextProperties("/repos","/fixtures","/zoekt",
                "team-a=local-key","","hook","","github.com","http://localhost",1024,1_048_576,6000,2,30,
                new com.wynk.codecontext.config.CodeContextProperties.Zoekt("index","clean","http://localhost"),
                new com.wynk.codecontext.config.CodeContextProperties.Graphify("graphify",false));
        var filter=new ApiKeyFilter(properties,verifier);
        try {
            var mcp=new org.springframework.mock.web.MockHttpServletRequest("POST","/mcp");
            mcp.addHeader("X-API-Key","local-key");
            filter.doFilter(mcp,new org.springframework.mock.web.MockHttpServletResponse(),(request,response)->
                    assertNull(org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication()));
            var bearer=new org.springframework.mock.web.MockHttpServletRequest("POST","/mcp");
            bearer.addHeader("Authorization",token(key,"context",NOW.plusSeconds(180),"at+jwt"));
            filter.doFilter(bearer,new org.springframework.mock.web.MockHttpServletResponse(),(request,response)->
                    assertEquals("team-a",org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getPrincipal()));
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
        var differentIssuerKey=new RSAKeyGenerator(2048).keyID("current").generate();
        assertNull(verifier.team(token(differentIssuerKey,"context",NOW.plusSeconds(180),"at+jwt")));
    }

    private String token(RSAKey key,String audience,Instant expiration,String typ) throws Exception {
        var claims=new JWTClaimsSet.Builder().issuer(ISSUER).subject("fixture-user").audience(audience)
                .issueTime(Date.from(NOW.minusSeconds(30))).expirationTime(Date.from(expiration)).claim("team","team-a").build();
        var token=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType(typ)).keyID(key.getKeyID()).build(),claims);
        token.sign(new RSASSASigner(key));
        return "Bearer "+token.serialize();
    }
}

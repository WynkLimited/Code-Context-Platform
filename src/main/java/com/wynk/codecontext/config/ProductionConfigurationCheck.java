package com.wynk.codecontext.config;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class ProductionConfigurationCheck {
    @Bean ApplicationRunner productionSettings(Environment env,CodeContextProperties p) {
        return args -> {
            if(java.util.Arrays.asList(env.getActiveProfiles()).contains("production")) {
                if(p.webhookSecret()==null||p.webhookSecret().length()<32||p.webhookSecret().contains("change-me"))throw new IllegalStateException("production WEBHOOK_SECRET must contain at least 32 non-default characters");
                if((p.gitAccessToken()==null||p.gitAccessToken().isBlank())&&
                        (env.getProperty("GITHUB_APP_PRIVATE_KEY_FILE","").isBlank()||
                         env.getProperty("GITHUB_APP_CLIENT_ID",env.getProperty("GITHUB_APP_ID","")).isBlank()))
                    throw new IllegalStateException("A read-only GIT_ACCESS_TOKEN or configured GitHub App is required in production");
                com.wynk.codecontext.security.ApiKeyRoster.requireProductionStrength(p.apiKeys(),"TEAM_API_KEYS");
                com.wynk.codecontext.security.ApiKeyRoster.requireProductionStrength(p.adminApiKeys(),"ADMIN_API_KEYS");
                if(java.util.stream.Stream.of("MCP_JWT_ISSUER","MCP_JWT_AUDIENCE","MCP_JWT_PUBLIC_JWKS_FILE")
                        .anyMatch(name->env.getProperty(name,"").isBlank()))
                    throw new IllegalStateException("production MCP requires audience-bound bearer authentication");
                if(p.mcpAllowedOrigins()==null||p.mcpAllowedOrigins().contains("*")||p.mcpAllowedOrigins().isBlank())throw new IllegalStateException("MCP_ALLOWED_ORIGINS must be an explicit exact allowlist");
                for(String origin:p.mcpAllowedOrigins().split(",")){String value=origin.strip();if(!value.startsWith("https://")&&!value.matches("http://(localhost|127\\.0\\.0\\.1)(:[0-9]+)?"))throw new IllegalStateException("production MCP origins must use HTTPS (except loopback)");}
                if(env.getProperty("spring.datasource.password")==null||env.getProperty("spring.datasource.password").contains("change_me"))throw new IllegalStateException("DATABASE_PASSWORD must be set in production");
                String kotlinIsolation=env.getProperty("code-context.kotlin-compiler-isolation",
                        env.getProperty("KOTLIN_COMPILER_ISOLATION","required"));
                if(!"required".equalsIgnoreCase(kotlinIsolation)&&!"docker".equalsIgnoreCase(kotlinIsolation))
                    throw new IllegalStateException("production kotlin-compiler-isolation must be required or docker; process is not OS-level isolation");
                requireIsolationScriptPresent(env);
            }
        };
    }

    static void requireIsolationScriptPresent(Environment env) {
        String configured=env.getProperty("CCP_ISOLATED_KOTLINC_SCRIPT",
                System.getenv().getOrDefault("CCP_ISOLATED_KOTLINC_SCRIPT","scripts/ci/run-isolated-kotlinc.sh"));
        var script=java.nio.file.Path.of(configured);
        if(!java.nio.file.Files.isRegularFile(script))
            throw new IllegalStateException("production kotlin isolation script is missing: "+configured);
        if(!java.nio.file.Files.isExecutable(script))
            throw new IllegalStateException("production kotlin isolation script is not executable: "+configured);
    }

    @Bean FlywayMigrationStrategy databaseRoleGuard(Environment env) {
        return flyway -> {
            if(java.util.Arrays.asList(env.getActiveProfiles()).contains("production"))requireNonSuperuser(new JdbcTemplate(flyway.getConfiguration().getDataSource()));
            flyway.migrate();
        };
    }

    static void requireNonSuperuser(JdbcTemplate jdbc) {
        Boolean superuser=jdbc.queryForObject("SELECT rolsuper FROM pg_roles WHERE rolname = current_user",Boolean.class);
        if(Boolean.TRUE.equals(superuser))throw new IllegalStateException("production DATABASE_USER must not be a PostgreSQL superuser");
    }
}

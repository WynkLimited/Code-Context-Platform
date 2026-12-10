package com.wynk.codecontext.runtime;

import com.wynk.codecontext.port.contract.extract.ExtractorFileSupport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.Yaml;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Service identity registry and environment-scoped alias resolution for HTTP service-to-service linking.
 */
@Service
public class ServiceRegistryService {

    public record ServiceAlias(
            String serviceName,
            String aliasType,
            String alias,
            String environment,
            String source,
            double confidence) {}

    public record ResolvedService(
            UUID serviceId,
            String serviceName,
            UUID repositoryId,
            String environment,
            String aliasType,
            double confidence,
            String provenance) {}

    private final JdbcTemplate jdbc;

    public ServiceRegistryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Persist discovered services and environment-scoped aliases for an indexed repository. */
    public void registerFromFiles(UUID repositoryId, String ownerTeam, String repositoryName,
                                  List<ExtractorFileSupport.SourceFile> files) {
        if (jdbc == null || repositoryId == null || files == null) return;
        List<ServiceAlias> discovered = discoverAliases(repositoryName, files);
        for (ServiceAlias item : discovered) {
            UUID serviceId = upsertService(repositoryId, item.serviceName(), "", ownerTeam);
            upsertAlias(serviceId, item.aliasType(), item.alias(), item.environment(), item.source(), item.confidence());
        }
    }

    /** Register or refresh service identity from a deployment or telemetry event. */
    public UUID registerDeploymentService(UUID repositoryId, String ownerTeam, String serviceName, String environment) {
        if (jdbc == null || repositoryId == null || serviceName == null || serviceName.isBlank()) return null;
        String normalized = normalizeServiceName(serviceName);
        UUID serviceId = upsertService(repositoryId, normalized, "", ownerTeam == null ? "" : ownerTeam);
        String env = (environment == null || environment.isBlank()) ? "*" : environment.strip().toLowerCase(Locale.ROOT);
        upsertAlias(serviceId, "DEPLOY_SERVICE", normalized, env, "deployment", 1.0);
        return serviceId;
    }

    /** Resolve a host, base URL, or service alias in the given environment. */
    public Optional<ResolvedService> resolveAlias(String team, String hostOrUrl, String environment) {
        if (jdbc == null || team == null || team.isBlank() || hostOrUrl == null || hostOrUrl.isBlank()) {
            return Optional.empty();
        }
        String candidate = extractHost(hostOrUrl);
        if (candidate == null || candidate.isBlank()) return Optional.empty();
        String env = (environment == null || environment.isBlank()) ? "*" : environment.strip().toLowerCase(Locale.ROOT);
        var rows = jdbc.query("""
                SELECT s.id, s.name, s.repository_id, sa.environment, sa.alias_type, sa.confidence
                FROM service_aliases sa
                JOIN services s ON s.id = sa.service_id
                JOIN repositories r ON r.id = s.repository_id AND r.enabled
                JOIN team_repository_access a ON a.repository_id = r.id AND a.team = ?
                WHERE lower(sa.alias) = lower(?) AND sa.environment IN (?, '*')
                ORDER BY (sa.environment = ?) DESC, sa.confidence DESC, s.name, s.id
                LIMIT 101
                """, (rs, n) -> new ResolvedService(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getObject("repository_id", UUID.class),
                rs.getString("environment"),
                rs.getString("alias_type"),
                rs.getDouble("confidence"),
                "DEPLOY_SERVICE".equals(rs.getString("alias_type")) || "SPRING_APP_NAME".equals(rs.getString("alias_type"))
                        ? "EXACT" : "DERIVED"),
                team, candidate, env, env);
        if (rows.isEmpty() || rows.size()==101) return Optional.empty();
        var first=rows.getFirst();
        boolean ambiguous=rows.stream().filter(row -> row.environment().equals(first.environment()))
                .anyMatch(row -> !row.serviceId().equals(first.serviceId()));
        return ambiguous ? Optional.empty() : Optional.of(first);
    }

    public UUID upsertService(UUID repositoryId, String name, String modulePath, String ownerTeam) {
        String normalized = normalizeServiceName(name);
        String mod = modulePath == null ? "" : modulePath.strip();
        UUID id = deterministicId("service:" + repositoryId + ":" + normalized + ":" + mod);
        jdbc.update("""
                INSERT INTO services(id, name, repository_id, module_path, owner_team)
                VALUES(?,?,?,?,?)
                ON CONFLICT (repository_id, name, module_path) DO UPDATE SET owner_team = excluded.owner_team
                """, id, normalized, repositoryId, mod, ownerTeam == null ? "" : ownerTeam);
        return jdbc.queryForObject("""
                SELECT id FROM services WHERE repository_id=? AND name=? AND module_path=?
                """, UUID.class, repositoryId, normalized, mod);
    }

    public void upsertAlias(UUID serviceId, String aliasType, String alias, String environment,
                            String source, double confidence) {
        if (serviceId == null || alias == null || alias.isBlank()) return;
        String env = (environment == null || environment.isBlank()) ? "*" : environment.strip().toLowerCase(Locale.ROOT);
        UUID id = deterministicId("alias:" + serviceId + ":" + aliasType + ":" + alias.toLowerCase(Locale.ROOT) + ":" + env);
        jdbc.update("""
                INSERT INTO service_aliases(id, service_id, alias_type, alias, environment, source, confidence)
                VALUES(?,?,?,?,?,?,?)
                ON CONFLICT (service_id, alias_type, alias, environment)
                DO UPDATE SET confidence = GREATEST(service_aliases.confidence, excluded.confidence),
                              source = excluded.source
                """, id, serviceId, aliasType, alias.strip(), env, source, confidence);
    }

    /** Static discovery of service identities and aliases from repository config & k8s/Helm manifests. */
    public static List<ServiceAlias> discoverAliases(String fallbackService, List<ExtractorFileSupport.SourceFile> files) {
        var out = new ArrayList<ServiceAlias>();
        if (files == null) return out;
        String primary = fallbackService == null ? "" : normalizeServiceName(fallbackService);

        // 1. Discover Spring/Quarkus app names and .codecontext.yaml
        for (var file : files) {
            String lower = file.path().toLowerCase(Locale.ROOT);
            if (lower.endsWith(".codecontext.yaml") || lower.endsWith(".codecontext.yml")) {
                parseCodeContextYaml(file, primary, out);
            } else if (lower.endsWith(".properties") || lower.endsWith(".yaml") || lower.endsWith(".yml")) {
                String appName = findYamlOrPropValue(file.content(), "spring.application.name");
                if (appName != null && !appName.isBlank()) {
                    String svc = normalizeServiceName(appName);
                    if (primary.isBlank()) primary = svc;
                    out.add(new ServiceAlias(svc, "SPRING_APP_NAME", svc, envFromPath(lower), file.path(), 0.95));
                }
                String quarkusName = findYamlOrPropValue(file.content(), "quarkus.application.name");
                if (quarkusName != null && !quarkusName.isBlank()) {
                    String svc = normalizeServiceName(quarkusName);
                    if (primary.isBlank()) primary = svc;
                    out.add(new ServiceAlias(svc, "QUARKUS_APP_NAME", svc, envFromPath(lower), file.path(), 0.95));
                }
                parseK8sOrHelmManifest(file, primary, out);
            }
        }
        return out;
    }

    /** Resolve a URL or host statically against discovered repository aliases or k8s DNS conventions. */
    public static Optional<String> resolveTargetServiceFromUrl(String urlOrHost, String environment,
                                                             List<ServiceAlias> knownAliases) {
        if (urlOrHost == null || urlOrHost.isBlank()) return Optional.empty();
        String host = extractHost(urlOrHost);
        if (host == null || host.isBlank() || host.contains("${")) return Optional.empty();
        if (knownAliases != null) {
            var matching=knownAliases.stream().filter(alias -> alias.alias().equalsIgnoreCase(host)).toList();
            var exact=matching.stream().filter(alias -> alias.environment().equals(environment)).toList();
            var candidates=(exact.isEmpty() ? matching.stream().filter(alias -> "*".equals(alias.environment())) : exact.stream())
                    .map(ServiceAlias::serviceName).distinct().toList();
            if (!matching.isEmpty()) return candidates.size()==1 ? Optional.of(candidates.getFirst()) : Optional.empty();
        }
        // Standard Kubernetes DNS: <service>.<namespace>.svc.cluster.local or <service>.svc
        String lowerHost = host.toLowerCase(Locale.ROOT);
        if (lowerHost.matches("[a-z0-9-]+(?:\\.[a-z0-9-]+)?\\.svc(?:\\.cluster\\.local)?")) {
            String svc = lowerHost.substring(0, lowerHost.indexOf('.'));
            if (!svc.isBlank()) return Optional.of(normalizeServiceName(svc));
        }
        // Simple internal service hostname (e.g. http://ledger-service:8080 or http://ledger-service/api)
        if (!lowerHost.equals("localhost") && !lowerHost.equals("127.0.0.1") && !lowerHost.contains(".")) {
            return Optional.of(normalizeServiceName(lowerHost));
        }
        return Optional.empty();
    }

    public static String extractHost(String urlOrHost) {
        String trimmed = urlOrHost.strip();
        if (trimmed.contains("://")) {
            try {
                URI uri = URI.create(trimmed);
                if (uri.getHost() != null && !uri.getHost().isBlank()) return uri.getHost();
            } catch (IllegalArgumentException ignored) {
                int schemeEnd = trimmed.indexOf("://") + 3;
                int slash = trimmed.indexOf('/', schemeEnd);
                String authority = slash < 0 ? trimmed.substring(schemeEnd) : trimmed.substring(schemeEnd, slash);
                int colon = authority.indexOf(':');
                return colon < 0 ? authority : authority.substring(0, colon);
            }
        }
        int slash = trimmed.indexOf('/');
        String hostPort = slash < 0 ? trimmed : trimmed.substring(0, slash);
        int colon = hostPort.indexOf(':');
        return colon < 0 ? hostPort : hostPort.substring(0, colon);
    }

    public static String normalizeServiceName(String raw) {
        if (raw == null) return "";
        return raw.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "-");
    }

    private static void parseCodeContextYaml(ExtractorFileSupport.SourceFile file, String fallbackService,
                                             List<ServiceAlias> out) {
        try {
            Object loaded = new Yaml().load(file.content());
            if (!(loaded instanceof Map<?, ?> root)) return;
            Object servicesObj = root.get("services");
            if (servicesObj instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof Map<?, ?> svcMap) {
                        String name = stringVal(svcMap.get("name"));
                        if (name.isBlank()) continue;
                        String svc = normalizeServiceName(name);
                        out.add(new ServiceAlias(svc, "CODECONTEXT_YAML", svc, "*", file.path(), 1.0));
                        if (svcMap.get("aliases") instanceof List<?> aliases) {
                            for (Object a : aliases) {
                                String alias = stringVal(a);
                                if (!alias.isBlank()) {
                                    out.add(new ServiceAlias(svc, "CODECONTEXT_YAML", extractHost(alias), "*", file.path(), 0.95));
                                }
                            }
                        }
                    } else if (item instanceof String s && !s.isBlank()) {
                        String svc = normalizeServiceName(s);
                        out.add(new ServiceAlias(svc, "CODECONTEXT_YAML", svc, "*", file.path(), 1.0));
                    }
                }
            }
            Object aliasesObj = root.get("aliases");
            if (aliasesObj instanceof Map<?, ?> aliasMap && !fallbackService.isBlank()) {
                for (var entry : aliasMap.entrySet()) {
                    String alias = stringVal(entry.getKey());
                    String target = stringVal(entry.getValue());
                    if (!alias.isBlank() && !target.isBlank()) {
                        out.add(new ServiceAlias(normalizeServiceName(target), "CODECONTEXT_YAML",
                                extractHost(alias), "*", file.path(), 0.95));
                    }
                }
            }
        } catch (Exception ignored) {
            // Malformed config never breaks indexing.
        }
    }

    private static void parseK8sOrHelmManifest(ExtractorFileSupport.SourceFile file, String fallbackService,
                                               List<ServiceAlias> out) {
        try {
            for (Object doc : new Yaml().loadAll(file.content())) {
                if (!(doc instanceof Map<?, ?> map)) continue;
                String kind = stringVal(map.get("kind"));
                if ("Service".equalsIgnoreCase(kind) && map.get("metadata") instanceof Map<?, ?> meta) {
                    String name = stringVal(meta.get("name"));
                    String ns = stringVal(meta.get("namespace"));
                    if (!name.isBlank()) {
                        String svc = normalizeServiceName(fallbackService.isBlank() ? name : fallbackService);
                        out.add(new ServiceAlias(svc, "K8S_SERVICE", name, "*", file.path(), 0.90));
                        if (!ns.isBlank()) {
                            out.add(new ServiceAlias(svc, "K8S_DNS", name + "." + ns + ".svc.cluster.local", "*", file.path(), 0.90));
                        }
                    }
                } else if ("Ingress".equalsIgnoreCase(kind) && map.get("spec") instanceof Map<?, ?> spec) {
                    String env = envFromPath(file.path().toLowerCase(Locale.ROOT));
                    if (spec.get("rules") instanceof List<?> rules) {
                        for (Object ruleObj : rules) {
                            if (ruleObj instanceof Map<?, ?> rule) {
                                String host = stringVal(rule.get("host"));
                                if (!host.isBlank() && !fallbackService.isBlank()) {
                                    out.add(new ServiceAlias(fallbackService, "INGRESS_HOST", host, env, file.path(), 0.85));
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Multi-doc or Helm templates may not be valid strict YAML.
        }
    }

    private static String findYamlOrPropValue(String content, String targetKey) {
        for (String line : content.split("\\R")) {
            String trimmed = line.strip();
            if (trimmed.startsWith(targetKey + "=") || trimmed.startsWith(targetKey + ":")) {
                int sep = trimmed.indexOf('=');
                if (sep < 0) sep = trimmed.indexOf(':');
                String val = trimmed.substring(sep + 1).strip();
                if (val.startsWith("\"") && val.endsWith("\"") && val.length() >= 2) {
                    val = val.substring(1, val.length() - 1);
                }
                return val;
            }
        }
        return null;
    }

    private static String envFromPath(String lowerPath) {
        var m = java.util.regex.Pattern.compile("(?:^|/)(?:application|values|bootstrap)-([a-z0-9_-]+)\\.(?:properties|ya?ml)$").matcher(lowerPath);
        return m.find() ? m.group(1) : "*";
    }

    private static String stringVal(Object obj) {
        return obj == null ? "" : String.valueOf(obj).strip();
    }

    private static UUID deterministicId(String seed) {
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }
}

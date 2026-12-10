package com.wynk.codecontext.port.contract.extract;

import com.wynk.codecontext.runtime.ServiceRegistryService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JavaHttpClientAstExtractorTest {

    @Test
    void detectsTypeBasedHttpClientsWithCallingMethodAndEnvResolution() {
        String java = """
                package com.acme;
                import org.springframework.web.client.RestTemplate;
                import org.springframework.web.reactive.function.client.WebClient;
                public class PaymentService {
                    private final RestTemplate customSender = new RestTemplate();
                    private final WebClient ledgerClient = WebClient.builder().baseUrl("${ledger.url}").build();

                    public void charge(String id) {
                        customSender.postForObject("http://ledger.payments.svc.cluster.local:8080/entries/" + id, null, String.class);
                        ledgerClient.get().uri("/entries/" + id).retrieve().bodyToMono(String.class);
                    }
                }
                """;
        var files = List.of(
                new ExtractorFileSupport.SourceFile("application.yml", "spring:\n  application:\n    name: payments-api\n"),
                new ExtractorFileSupport.SourceFile("application-prod.yml", "ledger:\n  url: http://ledger-service:8080\n")
        );
        var propsByEnv = ContractValueResolver.propertiesByEnvironment(files);
        var aliases = ServiceRegistryService.discoverAliases("payments-api", files);
        var calls = JavaHttpClientAstExtractor.extract(java, Map.of(), propsByEnv, aliases);

        assertTrue(calls.stream().anyMatch(c ->
                "POST".equals(c.httpMethod())
                        && "/entries/{}".equals(c.path())
                        && "ledger".equals(c.targetService())
                        && "DERIVED".equals(c.provenance())
                        && "com.acme.PaymentService#charge(String)".equals(c.callingMethod())
                        && "spring-rest-template".equals(c.framework())));

        assertTrue(calls.stream().anyMatch(c ->
                "GET".equals(c.httpMethod())
                        && "/entries/{}".equals(c.path())
                        && "ledger-service".equals(c.targetService())
                        && "prod".equals(c.environment())
                        && "DERIVED".equals(c.provenance())
                        && "spring-webclient".equals(c.framework())));

        // Default "*" environment has unresolved ${ledger.url} -> INFERRED, never confirmed
        assertTrue(calls.stream().anyMatch(c ->
                "GET".equals(c.httpMethod())
                        && "_".equals(c.targetService())
                        && "*".equals(c.environment())
                        && "INFERRED".equals(c.provenance())
                        && "ledger.url".equals(c.unresolvedConfigKey())
                        && c.confidence() <= 0.5));
    }

    @Test
    void rejectsAmbiguityAndDoesNotCrossEnvironmentAliases() {
        var aliases=List.of(
                new ServiceRegistryService.ServiceAlias("ledger-staging","INGRESS_HOST","ledger.internal","staging","fixture",0.9),
                new ServiceRegistryService.ServiceAlias("ledger-prod","INGRESS_HOST","ledger.internal","prod","fixture",0.9),
                new ServiceRegistryService.ServiceAlias("backup-prod","INGRESS_HOST","ledger.internal","prod","fixture",0.8));
        assertEquals("ledger-staging",ServiceRegistryService.resolveTargetServiceFromUrl(
                "https://ledger.internal","staging",aliases).orElseThrow());
        assertTrue(ServiceRegistryService.resolveTargetServiceFromUrl("https://ledger.internal","prod",aliases).isEmpty());
        assertTrue(ServiceRegistryService.resolveTargetServiceFromUrl("https://ledger.internal","local",aliases).isEmpty());
    }

    @Test
    void discoversAliasesFromCodeContextYamlAndK8sManifests() {
        var files = List.of(
                new ExtractorFileSupport.SourceFile(".codecontext.yaml",
                        "services:\n  - name: ledger-service\n    aliases:\n      - ledger.internal\n"),
                new ExtractorFileSupport.SourceFile("k8s/service.yaml",
                        "kind: Service\nmetadata:\n  name: ledger-svc\n  namespace: payments\n")
        );
        var aliases = ServiceRegistryService.discoverAliases("ledger-service", files);
        assertTrue(aliases.stream().anyMatch(a -> "ledger.internal".equals(a.alias()) && "ledger-service".equals(a.serviceName())));
        assertTrue(aliases.stream().anyMatch(a -> "ledger-svc.payments.svc.cluster.local".equals(a.alias())));
    }
}

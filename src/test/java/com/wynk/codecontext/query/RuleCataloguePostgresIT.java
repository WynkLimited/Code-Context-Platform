package com.wynk.codecontext.query;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RuleCataloguePostgresIT {
    @Test void cataloguesMeasuresAndRetiresRulesWithOwnerAndRevisionChecks() {
        var url=System.getenv().getOrDefault("DATABASE_URL","jdbc:postgresql://localhost:5432/code_context_test");
        var user=System.getenv().getOrDefault("DATABASE_USER","code_context");
        var password=System.getenv().getOrDefault("DATABASE_PASSWORD","integration_test_password");
        var admin=new JdbcTemplate(new DriverManagerDataSource(url,user,password));
        assertTrue(admin.queryForObject("SELECT current_database()",String.class).endsWith("_test"));
        var schema="rules_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE SCHEMA "+schema);
        try {
            var ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+schema+",public",user,password);
            new ResourceDatabasePopulator(new ClassPathResource("db/migration/V31__rule_catalogue.sql")).execute(ds);
            var store=new RuleCatalogueStore(new JdbcTemplate(ds));
            var controller=new RuleCatalogueController(store);
            var owner=new TestingAuthenticationToken("writers","unused","ROLE_ADMIN");
            var other=new TestingAuthenticationToken("other","unused","ROLE_ADMIN");
            var reader=new TestingAuthenticationToken("writers","unused","ROLE_TEAM");
            var definition=new RuleCatalogueController.Definition("v1","Test the public invariant","src/AGENTS.md");
            assertThrows(AccessDeniedException.class,()->controller.create("rule",definition,reader));
            controller.create("rule",definition,owner);
            controller.create("rule",definition,owner);
            assertThrows(ResponseStatusException.class,()->controller.create("rule",definition,other));

            var monday=LocalDate.of(2025,1,6);
            var precision=new RuleCatalogueController.Precision("v1",monday,"review-corpus",30,18,2);
            controller.precision("rule",precision,owner);
            controller.precision("rule",precision,owner);
            var conflicting=new RuleCatalogueController.Precision("v1",monday,"review-corpus",30,15,5);
            assertThrows(ResponseStatusException.class,()->controller.precision("rule",conflicting,owner));
            var hints=store.hintsForPaths("writers",List.of("src/Foo.java"));
            assertEquals(1,hints.size());
            assertEquals(0.9,hints.getFirst().get("precision"));
            assertTrue(store.hintsForPaths("other",List.of("src/Foo.java")).isEmpty());

            var retirement=new RuleCatalogueController.Retirement("v1","review-corpus");
            assertThrows(ResponseStatusException.class,()->controller.retire("rule",retirement,other));
            controller.retire("rule",retirement,owner);
            controller.retire("rule",retirement,owner);
            assertTrue(store.hintsForPaths("writers",List.of("src/Foo.java")).isEmpty());
            assertThrows(ResponseStatusException.class,()->controller.precision("rule",precision,owner));
        } finally {
            admin.execute("DROP SCHEMA "+schema+" CASCADE");
        }
    }
}

package com.wynk.codecontext.query;

import com.wynk.codecontext.config.CodeContextProperties;
import com.wynk.codecontext.repo.GitRepositoryManager;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ApplicableRulesResolverTest {
    @TempDir Path temp;

    @Test
    @SuppressWarnings("unchecked")
    void nestedInstructionOverridesRootForScopedPaths() throws Exception {
        Path root = Files.createDirectory(temp.resolve("repo"));
        try (Git git = Git.init().setDirectory(root.toFile()).setInitialBranch("main").call()) {
            Files.writeString(root.resolve("AGENTS.md"), "root rule\n");
            Files.createDirectories(root.resolve("src/main"));
            Files.writeString(root.resolve("src/AGENTS.md"), "src rule\n");
            Files.writeString(root.resolve("src/main/App.java"), "class App {}\n");
            git.add().addFilepattern(".").call();
            git.commit().setMessage("fixture").setAuthor("t", "t@example.com").setCommitter("t", "t@example.com").call();
        }
        String commit;
        try (Git git = Git.open(root.toFile())) {
            commit = git.getRepository().resolve("HEAD").name();
        }
        var props = new CodeContextProperties(temp.resolve("mirrors").toString(), temp.resolve("sources").toString(),
                temp.resolve("zoekt").toString(), "t=k", "t=a", "", "", "github.com", "http://localhost",
                1024, 1024, 6000, 2, 30,
                new CodeContextProperties.Zoekt("i", "c", "http://localhost"),
                new CodeContextProperties.Graphify("graphify", false));
        var resolver = new ApplicableRulesResolver(new GitRepositoryManager(props));
        var resolved = resolver.resolve(root, commit, List.of("src/main/App.java", "README.md"));
        assertEquals("COMPLETE", resolved.get("status"));
        var rules = (List<Map<String, Object>>) resolved.get("rules");
        assertEquals(2, rules.size());
        var srcRules = (List<Map<String, Object>>) rules.getFirst().get("rules");
        assertEquals(1, srcRules.size());
        assertEquals("src/AGENTS.md", srcRules.getFirst().get("path"));
        var readme = rules.stream().filter(row -> "README.md".equals(row.get("path"))).findFirst().orElseThrow();
        var readmeRules = (List<Map<String, Object>>) readme.get("rules");
        assertEquals(1, readmeRules.size());
        assertEquals("AGENTS.md", readmeRules.getFirst().get("path"));
    }
}

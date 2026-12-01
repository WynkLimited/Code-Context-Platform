package com.wynk.codecontext.index;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MavenSourceLayoutTest {
    @TempDir Path root;
    @Test void includesOnlyDeclaredModuleSourceRootsAndExcludesNestedUndeclaredModules() {
        var modules=List.of(module("",List.of()),module("app",List.of("api")),module("api",List.of()),module("app/hidden",List.of()),module("unrelated",List.of()));
        var roots=List.of(root.resolve("src/main/java"),root.resolve("app/src/main/java"),root.resolve("api/src/main/java"),root.resolve("app/hidden/src/main/java"),root.resolve("unrelated/src/main/java"));
        assertEquals(List.of(roots.get(1),roots.get(2)),MavenSourceLayout.sourceRoots(root,"app",roots,modules));
        assertEquals(List.of(roots.getFirst()),MavenSourceLayout.sourceRoots(root,"",roots,modules));
        assertEquals("app/hidden",MavenSourceLayout.moduleFor("app/hidden/src/main/java/Hidden.java",modules));
    }
    @Test void compilesKotlinDependenciesFirstEvenWhenGitPathsSortConsumersFirst() {
        var modules=List.of(module("a-consumer",List.of("m-bridge","z-api")),module("m-bridge",List.of("z-api")),module("z-api",List.of()));
        assertEquals(List.of("z-api","m-bridge","a-consumer"),MavenSourceLayout.compilationOrder(List.of("a-consumer","m-bridge","z-api"),modules));
        assertEquals(List.of("z-api","m-bridge"),MavenSourceLayout.compilationOrder(List.of("m-bridge","z-api"),modules));
        assertThrows(IllegalArgumentException.class,()->MavenSourceLayout.compilationOrder(List.of("a"),List.of(module("a",List.of("b")),module("b",List.of("a")))));
    }
    @Test void keepsNonMavenSourceFallbackWithoutInventingModuleDependencies() {
        var roots=List.of(root.resolve("flat-sources"));
        assertEquals(roots,MavenSourceLayout.sourceRoots(root,"",roots,List.of()));
        assertEquals(java.util.Set.of(""),MavenSourceLayout.visibleModules("",List.of()));
    }
    private static MavenClasspathResolver.ModuleClasspath module(String path,List<String> dependencies){return new MavenClasspathResolver.ModuleClasspath(path,"fixture",path,"1","jar",List.of(),"fingerprint","RESOLVED",null,List.of(),dependencies);}
}

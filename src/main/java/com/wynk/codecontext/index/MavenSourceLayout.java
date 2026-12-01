package com.wynk.codecontext.index;

import java.io.File;
import java.nio.file.Path;
import java.util.*;

/** Declared source visibility and dependency-first compiler order for one immutable reactor. */
final class MavenSourceLayout {
    static String moduleFor(String file,List<MavenClasspathResolver.ModuleClasspath> modules) {
        return modules.stream().map(MavenClasspathResolver.ModuleClasspath::modulePath)
                .filter(p->!p.isBlank()&&(file.equals(p+"/pom.xml")||file.startsWith(p+"/")))
                .max(Comparator.comparingInt(String::length)).orElse("");
    }
    static Set<String> visibleModules(String module,List<MavenClasspathResolver.ModuleClasspath> modules) {
        var visible=new LinkedHashSet<String>();visible.add(module);
        modules.stream().filter(m->m.modulePath().equals(module)).findFirst().ifPresent(m->visible.addAll(m.reactorModules()));
        return Collections.unmodifiableSet(visible);
    }
    static List<Path> sourceRoots(Path snapshot,String module,Collection<Path> roots,List<MavenClasspathResolver.ModuleClasspath> modules) {
        if(modules.isEmpty())return List.copyOf(roots);
        var visible=visibleModules(module,modules);
        var selected=roots.stream().filter(root->visible.contains(moduleFor(snapshot.relativize(root).toString().replace(File.separatorChar,'/'),modules))).toList();
        return selected.isEmpty()?List.of(snapshot.resolve(module)):selected;
    }
    static List<String> compilationOrder(List<String> requested,List<MavenClasspathResolver.ModuleClasspath> modules) {
        var order=new LinkedHashSet<String>();var visiting=new HashSet<String>();var visited=new HashSet<String>();
        for(String module:requested)visit(module,Set.copyOf(requested),modules,visiting,visited,order);
        return List.copyOf(order);
    }
    private static void visit(String module,Set<String> requested,List<MavenClasspathResolver.ModuleClasspath> modules,Set<String> visiting,Set<String> visited,Set<String> order) {
        if(visited.contains(module))return;
        if(!visiting.add(module))throw new IllegalArgumentException("cyclic Maven source-module dependencies");
        var entry=modules.stream().filter(m->m.modulePath().equals(module)).findFirst();
        if(entry.isPresent())for(String dependency:entry.get().reactorModules())visit(dependency,requested,modules,visiting,visited,order);
        visiting.remove(module);visited.add(module);if(requested.contains(module))order.add(module);
    }
}

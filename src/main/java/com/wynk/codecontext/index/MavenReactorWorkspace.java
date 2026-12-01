package com.wynk.codecontext.index;

import org.apache.maven.model.Model;
import org.apache.maven.model.io.xpp3.MavenXpp3Writer;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.graph.DependencyNode;
import org.eclipse.aether.repository.WorkspaceReader;
import org.eclipse.aether.repository.WorkspaceRepository;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Effective snapshot models scoped by declared aggregation, never synthetic jars or build execution. */
final class MavenReactorWorkspace implements AutoCloseable {
    private final WorkspaceRepository repository=new WorkspaceRepository("code-context-snapshot");
    private final Map<Path,Model> models;
    private final Map<Path,Path> poms=new LinkedHashMap<>();
    private final Map<Path,Set<Path>> groups=new HashMap<>();
    private final Path root,temporary;
    MavenReactorWorkspace(Path root,Map<Path,Model> models)throws IOException {
        this.root=root;this.models=Map.copyOf(models);temporary=Files.createTempDirectory("ccp-reactor-models-");
        try {
            var adjacency=new LinkedHashMap<Path,Set<Path>>();for(Path pom:models.keySet())adjacency.put(pom,new LinkedHashSet<>());
            var aggregators=new HashMap<Path,Path>();var aggregationGraph=new LinkedHashMap<String,List<String>>();
            for(var entry:models.entrySet()) {
                Path source=entry.getKey();Model model=entry.getValue();
                var children=new ArrayList<String>();
                for(String declared:model.getModules()) {
                    Path module=source.getParent().resolve(declared).normalize();if(!module.getFileName().toString().equals("pom.xml"))module=module.resolve("pom.xml");
                    if(!module.startsWith(root)||!models.containsKey(module))throw new IOException("Maven reactor module outside captured snapshot or missing");
                    if(aggregators.putIfAbsent(module,source)!=null)throw new IOException("ambiguous Maven reactor aggregation");
                    children.add(module.toString());adjacency.get(source).add(module);adjacency.get(module).add(source);
                }
                aggregationGraph.put(source.toString(),List.copyOf(children));
                var effective=model.clone();effective.setParent(null);effective.setBuild(null);effective.setReporting(null);
                effective.setProfiles(List.of());effective.setRepositories(List.of());effective.setPluginRepositories(List.of());
                effective.setDependencies(effective.getDependencies().stream().filter(d->!"test".equals(d.getScope())&&!"system".equals(d.getScope())).toList());
                var xml=new StringWriter();new MavenXpp3Writer().write(xml,effective);
                Path pom=temporary.resolve(poms.size()+".pom");Files.writeString(pom,xml.toString());poms.put(source,pom);
            }
            var validatedAggregates=new HashSet<String>();
            for(String aggregate:aggregationGraph.keySet())acyclic(aggregate,aggregationGraph,new HashSet<>(),validatedAggregates);
            for(Path pom:models.keySet()) {
                if(groups.containsKey(pom))continue;
                var component=new LinkedHashSet<Path>();var pending=new ArrayDeque<Path>();pending.add(pom);
                while(!pending.isEmpty()){Path next=pending.removeFirst();if(component.add(next))pending.addAll(adjacency.get(next));}
                var group=Collections.unmodifiableSet(component);for(Path member:group)groups.put(member,group);
                new View(group).validate();
            }
        }catch(IOException|RuntimeException failure){try{close();}catch(IOException cleanup){failure.addSuppressed(cleanup);}throw failure;}
    }
    View forModule(Path pom)throws IOException{return new View(groups.get(pom));}
    final class View implements WorkspaceReader {
        private final Map<String,Path> members=new LinkedHashMap<>();
        View(Set<Path> group)throws IOException {
            for(Path pom:group) {
                var model=models.get(pom);String key=coordinate(model.getGroupId(),model.getArtifactId(),model.getVersion());
                if(members.put(key,pom)!=null)throw new IOException("duplicate Maven reactor coordinates");
            }
        }
        void validate()throws IOException {
            var graph=new LinkedHashMap<String,List<String>>();
            for(var entry:members.entrySet())graph.put(entry.getKey(),models.get(entry.getValue()).getDependencies().stream()
                    .filter(d->!"test".equals(d.getScope())&&!"system".equals(d.getScope()))
                    .map(d->coordinate(d.getGroupId(),d.getArtifactId(),d.getVersion())).filter(members::containsKey).toList());
            var complete=new HashSet<String>();for(String module:graph.keySet())acyclic(module,graph,new HashSet<>(),complete);
        }
        @Override public WorkspaceRepository getRepository(){return repository;}
        @Override public File findArtifact(Artifact artifact) {
            Path pom=members.get(coordinate(artifact));return pom!=null&&artifact.getExtension().equals("pom")&&artifact.getClassifier().isEmpty()?poms.get(pom).toFile():null;
        }
        @Override public List<String> findVersions(Artifact artifact) {
            if(!artifact.getClassifier().isEmpty()||!Set.of("jar","pom").contains(artifact.getExtension()))return List.of();
            String prefix=artifact.getGroupId()+":"+artifact.getArtifactId()+":";
            return members.entrySet().stream().filter(e->e.getKey().startsWith(prefix))
                    .filter(e->artifact.getExtension().equals("pom")||"jar".equals(models.get(e.getValue()).getPackaging()))
                    .map(e->e.getKey().substring(prefix.length())).toList();
        }
        boolean sourceArtifact(Artifact artifact) {
            if(artifact==null||!artifact.getClassifier().isEmpty())return false;
            Path pom=members.get(coordinate(artifact));
            return pom!=null&&(artifact.getExtension().equals("pom")||artifact.getExtension().equals("jar")&&"jar".equals(models.get(pom).getPackaging()));
        }
        List<String> sourceModules(DependencyNode node) {
            var paths=new LinkedHashSet<String>();var seen=Collections.newSetFromMap(new IdentityHashMap<DependencyNode,Boolean>());
            collect(node,paths,seen);return List.copyOf(paths);
        }
        private void collect(DependencyNode node,Set<String> paths,Set<DependencyNode> seen) {
            if(!seen.add(node))return;
            var artifact=node.getArtifact();
            if(sourceArtifact(artifact)&&artifact.getExtension().equals("jar"))paths.add(root.relativize(members.get(coordinate(artifact)).getParent()).toString().replace(File.separatorChar,'/'));
            for(var child:node.getChildren())collect(child,paths,seen);
        }
    }
    private static void acyclic(String module,Map<String,List<String>> graph,Set<String> visiting,Set<String> complete)throws IOException {
        if(complete.contains(module))return;
        if(!visiting.add(module))throw new IOException("cyclic Maven reactor dependencies");
        for(String dependency:graph.getOrDefault(module,List.of()))acyclic(dependency,graph,visiting,complete);
        visiting.remove(module);complete.add(module);
    }
    private static String coordinate(Artifact artifact){return coordinate(artifact.getGroupId(),artifact.getArtifactId(),artifact.getVersion());}
    private static String coordinate(String group,String artifact,String version){return group+":"+artifact+":"+version;}
    @Override public void close()throws IOException {
        try(var paths=Files.walk(temporary)){for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}
    }
}

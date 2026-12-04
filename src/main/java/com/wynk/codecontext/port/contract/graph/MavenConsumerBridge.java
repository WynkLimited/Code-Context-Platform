package com.wynk.codecontext.port.contract.graph;

import com.wynk.codecontext.port.contract.ContractModels.ContractExport;
import com.wynk.codecontext.port.contract.ContractModels.ContractIdentity;
import com.wynk.codecontext.port.contract.ContractModels.ContractImport;
import com.wynk.codecontext.port.contract.ContractModels.ContractIndex;
import com.wynk.codecontext.port.contract.ContractModels.ContractType;
import com.wynk.codecontext.port.contract.compat.CompatibilityModels.ContractChange;

import java.util.*;

/** Routes consumers of a changed Maven artifact, including directly dependent reactor artifacts. */
public final class MavenConsumerBridge {
    private MavenConsumerBridge() {}
    public static List<String> consumerMatchKeys(ContractIndex originHead, ContractChange change) {
        return change == null ? List.of() : consumerMatchKeys(originHead, change.identity());
    }
    public static List<String> consumerMatchKeys(ContractIndex originHead, ContractIdentity identity) {
        if (identity == null) return List.of();
        if (identity.type() != ContractType.MAVEN || originHead == null) return List.of(identity.canonicalKey());
        var keys = new LinkedHashSet<String>(); keys.add(identity.canonicalKey());
        Map<String,String> artifactByPom = new HashMap<>();
        for (ContractExport export : originHead.exportsOf(ContractType.MAVEN))
            if (export.sourceFile() != null && export.sourceFile().endsWith("pom.xml")) artifactByPom.put(normalize(export.sourceFile()), export.canonicalKey());
        for (ContractImport imp : originHead.importsOf(ContractType.MAVEN))
            if (identity.canonicalKey().equals(imp.canonicalKey())) {
                String artifact = artifactByPom.get(normalize(imp.sourceFile())); if (artifact != null) keys.add(artifact);
            }
        return List.copyOf(keys);
    }
    public static List<String> consumerImportFiles(ContractIndex consumer, List<String> keys) {
        var files=new TreeSet<String>();
        if (consumer != null && keys != null) for(String key:keys) {
            files.addAll(consumer.importingFiles(key));
            if(key.startsWith("rest:")) for(ContractImport imp:consumer.importsOf(ContractType.REST))
                if(restMatches(key,imp.canonicalKey())&&imp.sourceFile()!=null) files.add(imp.sourceFile());
        }
        return List.copyOf(files);
    }
    public static boolean consumerImports(ContractIndex consumer,List<String> keys) { return !consumerImportFiles(consumer,keys).isEmpty(); }
    private static boolean restMatches(String provider,String consumer) {
        if(provider.equals(consumer))return true;
        String[] p=restParts(provider),c=restParts(consumer);
        if(p==null||c==null)return false;
        // parts: [serviceOrEmpty, METHOD, path]
        boolean methodOk=p[1].equals("*")||c[1].equals("*")||p[1].equals(c[1]);
        boolean pathOk=p[2].equals(c[2]);
        // Named services must match. Unresolved consumer '_' may match a resolved provider.
        boolean serviceOk=p[0].equals(c[0])
                || ((p[0].isEmpty()||"_".equals(p[0]))&&(c[0].isEmpty()||"_".equals(c[0])))
                || (!"_".equals(p[0])&&!p[0].isEmpty()&&"_".equals(c[0]));
        return methodOk&&pathOk&&serviceOk;
    }
    /** Parse rest:<METHOD>:<path> or rest:<service>:<METHOD>:<path>. */
    private static String[] restParts(String key) {
        if(key==null||!key.startsWith("rest:"))return null;
        String body=key.substring(5);
        String[] three=body.split(":",3);
        if(three.length==3&&looksLikeMethod(three[1])) {
            return new String[]{three[0].toLowerCase(Locale.ROOT),three[1].toUpperCase(Locale.ROOT),three[2]};
        }
        String[] two=body.split(":",2);
        if(two.length==2)return new String[]{"",two[0].toUpperCase(Locale.ROOT),two[1]};
        return null;
    }
    private static boolean looksLikeMethod(String part) {
        if(part==null)return false;
        return switch(part.toUpperCase(Locale.ROOT)) {
            case "GET","POST","PUT","DELETE","PATCH","HEAD","OPTIONS","TRACE","*" -> true;
            default -> false;
        };
    }
    private static String normalize(String path) { return path == null ? "" : path.replace('\\','/').toLowerCase(Locale.ROOT); }
}

package com.wynk.codecontext.index;

import com.google.protobuf.DescriptorProtos;
import com.google.protobuf.Descriptors;
import com.google.protobuf.DynamicMessage;
import com.wynk.codecontext.repo.GitRepositoryManager.SourceFile;
import com.wynk.codecontext.security.PathContainment;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Commit-bound evidence from an operator-provisioned, read-only SCIP inbox. */
final class ScipArtifact {
    static final String TOOL_VERSION="0.14.2";
    private static final Descriptors.Descriptor INDEX=descriptor();
    private final byte[] content;
    private final JsonNode blobs;
    private final String fingerprint;
    private final String dependencyFingerprint;
    private final String producer;

    private ScipArtifact(byte[] content,JsonNode blobs,String fingerprint,String dependencyFingerprint,String producer) {
        this.content=content;
        this.blobs=blobs;
        this.fingerprint=fingerprint;
        this.dependencyFingerprint=dependencyFingerprint;
        this.producer=producer;
    }

    static ScipArtifact load(String inbox,UUID repository,String commit,JsonMapper json) throws Exception {
        if(inbox==null||inbox.isBlank())return null;
        Path configured=Path.of(inbox);
        if(!Files.exists(configured,LinkOption.NOFOLLOW_LINKS))return null;
        Path root=configured.toRealPath();
        Path base=root.resolve(repository.toString());
        Path manifestPath=base.resolve(commit+".json");
        PathContainment.rejectSymlinkAncestors(root,manifestPath);
        if(!Files.exists(manifestPath,LinkOption.NOFOLLOW_LINKS))return null;
        JsonNode manifest=json.readTree(read(manifestPath,2*1024*1024));
        if(!commit.equals(manifest.path("commit").asText())||
                !TOOL_VERSION.equals(manifest.path("scipJavaVersion").asText())||!manifest.path("blobs").isObject())
            throw new IOException("SCIP manifest does not match the requested revision or tool version");
        Path contentPath=base.resolve(commit+".scip");
        PathContainment.rejectSymlinkAncestors(root,contentPath);
        byte[] content=read(contentPath,32*1024*1024);
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        if(!digest.equals(manifest.path("sha256").asText()))throw new IOException("SCIP artifact digest mismatch");
        String dependencyFingerprint=textOrNull(manifest,"dependencyFingerprint");
        String producer=textOrNull(manifest,"producer");
        if(producer!=null&&producer.length()>128)throw new IOException("SCIP producer identity exceeds the limit");
        if(dependencyFingerprint!=null&&dependencyFingerprint.length()>4096)
            throw new IOException("SCIP dependency fingerprint exceeds the limit");
        return new ScipArtifact(content,manifest.path("blobs"),digest,dependencyFingerprint,producer);
    }

    String fingerprint() {return fingerprint;}
    String dependencyFingerprint() {return dependencyFingerprint;}
    String producer() {return producer;}

    private static String textOrNull(JsonNode node,String field) {
        JsonNode value=node.get(field);
        if(value==null||value.isNull()||!value.isValueNode())return null;
        String text=value.asText();
        return text==null||text.isBlank()?null:text;
    }

    void persist(JdbcTemplate jdbc,UUID repository,UUID generation,String commit,List<SourceFile> sources) throws IOException {
        var sourceByPath=new HashMap<String,SourceFile>();
        for(var source:sources)sourceByPath.put(source.path(),source);
        var index=DynamicMessage.parseFrom(INDEX,content);
        var symbols=new LinkedHashMap<String,String>();
        var occurrences=new ArrayList<Occurrence>();
        var relationships=new ArrayList<Relationship>();
        var indexedPaths=new java.util.HashSet<String>();
        for(var document:messages(index,"documents")) {
            String path=text(document,"relative_path");
            SourceFile source=sourceByPath.get(path);
            if(!indexedPaths.add(path)||source==null||!source.blobSha().equals(blobs.path(path).asText()))
                throw new IOException("SCIP document does not match the immutable Git source");
            String providedText=text(document,"text");
            if(!providedText.isEmpty()&&!providedText.equals(source.content()))
                throw new IOException("SCIP document contents do not match Git");
            String encoding=value(document,"position_encoding").toString();
            if("UnspecifiedPositionEncoding".equals(encoding)) {
                if(!"java".equals(text(document,"language")))throw new IOException("SCIP position encoding is unspecified");
                encoding="UTF16CodeUnitOffsetFromLineStart";
            }
            var lines=source.content().split("\\r\\n|\\r|\\n",-1);
            readSymbols(messages(document,"symbols"),path,symbols,relationships);
            for(var occurrence:messages(document,"occurrences")) {
                String symbol=identity(text(occurrence,"symbol"),path);
                if(symbol==null)continue;
                if(occurrences.size()>=500_000)throw new IOException("SCIP occurrence limit exceeded");
                var range=range(occurrence);
                validate(range,lines,encoding);
                symbols.putIfAbsent(symbol,symbol);
                occurrences.add(new Occurrence(symbol,path,range,encoding,number(occurrence,"symbol_roles")));
            }
        }
        readSymbols(messages(index,"external_symbols"),null,symbols,relationships);
        if(indexedPaths.isEmpty()||indexedPaths.size()!=blobs.size()||symbols.size()>250_000||relationships.size()>250_000)
            throw new IOException("SCIP artifact coverage or size is invalid");
        var identities=new ArrayList<>(symbols.entrySet());
        jdbc.batchUpdate("""
            INSERT INTO semantic_symbols(repository_id,generation_id,commit_sha,symbol_key,declaring_type,signature,symbol_kind,resolution_status)
            VALUES(?,?,?,?,?,?,'SCIP','RESOLVED')
            """,identities,500,(ps,entry)->{
                ps.setObject(1,repository);ps.setObject(2,generation);ps.setString(3,commit);
                ps.setString(4,entry.getKey());ps.setString(5,entry.getValue());ps.setString(6,entry.getKey());
            });
        var ids=new HashMap<String,Long>();
        jdbc.query("SELECT symbol_key,id FROM semantic_symbols WHERE generation_id=? AND symbol_kind='SCIP'",rs-> {
            ids.put(rs.getString(1),rs.getLong(2));
        },generation);
        jdbc.batchUpdate("""
            INSERT INTO symbol_occurrences(generation_id,symbol_id,file_path,start_line,start_column,end_line,end_column,position_encoding,roles)
            VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
            """,occurrences,500,(ps,o)->{
                ps.setObject(1,generation);ps.setLong(2,ids.get(o.symbol));ps.setString(3,o.path);
                ps.setInt(4,o.range.startLine);ps.setInt(5,o.range.startColumn);ps.setInt(6,o.range.endLine);
                ps.setInt(7,o.range.endColumn);ps.setString(8,o.encoding);ps.setInt(9,o.roles);
            });
        jdbc.batchUpdate("""
            INSERT INTO semantic_symbol_relationships(generation_id,source_symbol,target_symbol,reference_link,implementation_link,type_definition_link,definition_link)
            VALUES(?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
            """,relationships,500,(ps,r)->{
                ps.setObject(1,generation);ps.setLong(2,ids.get(r.source));ps.setLong(3,ids.get(r.target));
                ps.setBoolean(4,r.reference);ps.setBoolean(5,r.implementation);
                ps.setBoolean(6,r.typeDefinition);ps.setBoolean(7,r.definition);
            });
    }

    private static void readSymbols(List<DynamicMessage> records,String path,Map<String,String> symbols,List<Relationship> relationships)
            throws IOException {
        for(var record:records) {
            String symbol=identity(text(record,"symbol"),path);
            if(symbol==null)continue;
            String display=text(record,"display_name");
            if(display.length()>512)throw new IOException("SCIP display name exceeds the limit");
            symbols.put(symbol,display.isBlank()?symbol:display);
            for(var link:messages(record,"relationships")) {
                String target=identity(text(link,"symbol"),path);
                if(target==null)continue;
                symbols.putIfAbsent(target,target);
                relationships.add(new Relationship(symbol,target,(boolean)value(link,"is_reference"),(boolean)value(link,"is_implementation"),
                        (boolean)value(link,"is_type_definition"),(boolean)value(link,"is_definition")));
            }
        }
    }

    private static String identity(String symbol,String path) throws IOException {
        if(symbol.isEmpty())return null;
        if(symbol.length()>1500||symbol.chars().anyMatch(Character::isISOControl))throw new IOException("invalid SCIP symbol");
        if(!symbol.startsWith("local "))return symbol;
        if(path==null)throw new IOException("external SCIP symbol cannot be local");
        return path.length()+":"+path+":"+symbol;
    }

    private static Range range(DynamicMessage occurrence) throws IOException {
        var single=occurrence.getDescriptorForType().findFieldByName("single_line_range");
        if(occurrence.hasField(single)) {
            var range=(DynamicMessage)occurrence.getField(single);
            int line=number(range,"line");
            return new Range(line,number(range,"start_character"),line,number(range,"end_character"));
        }
        var multi=occurrence.getDescriptorForType().findFieldByName("multi_line_range");
        if(occurrence.hasField(multi)) {
            var range=(DynamicMessage)occurrence.getField(multi);
            return new Range(number(range,"start_line"),number(range,"start_character"),number(range,"end_line"),number(range,"end_character"));
        }
        @SuppressWarnings("unchecked")
        var values=(List<Integer>)value(occurrence,"range");
        if(values.size()==3)return new Range(values.get(0),values.get(1),values.get(0),values.get(2));
        if(values.size()==4)return new Range(values.get(0),values.get(1),values.get(2),values.get(3));
        throw new IOException("invalid SCIP range");
    }

    private static void validate(Range range,String[] lines,String encoding) throws IOException {
        if(range.startLine<0||range.endLine<range.startLine||range.endLine>=lines.length||
                range.startColumn<0||range.endColumn<0||range.startLine==range.endLine&&range.endColumn<range.startColumn||
                range.startColumn>length(lines[range.startLine],encoding)||range.endColumn>length(lines[range.endLine],encoding))
            throw new IOException("SCIP range exceeds the immutable source");
    }

    private static int length(String line,String encoding) throws IOException {
        return switch(encoding) {
            case "UTF16CodeUnitOffsetFromLineStart" -> line.length();
            case "UTF8CodeUnitOffsetFromLineStart" -> line.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            case "UTF32CodeUnitOffsetFromLineStart" -> line.codePointCount(0,line.length());
            default -> throw new IOException("unsupported SCIP position encoding");
        };
    }

    private static byte[] read(Path path,int limit) throws IOException {
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new IOException("SCIP artifact must be a regular file");
        try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes=in.readNBytes(limit+1);
            if(bytes.length>limit)throw new IOException("SCIP artifact exceeds its size limit");
            return bytes;
        }
    }

    private static Descriptors.Descriptor descriptor() {
        try(var stream=ScipArtifact.class.getResourceAsStream("/scip/scip.desc")) {
            var schema=DescriptorProtos.FileDescriptorSet.parseFrom(stream).getFile(0);
            return Descriptors.FileDescriptor.buildFrom(schema,new Descriptors.FileDescriptor[0]).findMessageTypeByName("Index");
        } catch(Exception failure) {
            throw new IllegalStateException("could not load the pinned SCIP schema",failure);
        }
    }

    private static Object value(DynamicMessage message,String field) {return message.getField(message.getDescriptorForType().findFieldByName(field));}
    private static String text(DynamicMessage message,String field) {return (String)value(message,field);}
    private static int number(DynamicMessage message,String field) {return (int)value(message,field);}
    @SuppressWarnings("unchecked")
    private static List<DynamicMessage> messages(DynamicMessage message,String field) {return (List<DynamicMessage>)value(message,field);}
    private record Range(int startLine,int startColumn,int endLine,int endColumn) {}
    private record Occurrence(String symbol,String path,Range range,String encoding,int roles) {}
    private record Relationship(String source,String target,boolean reference,boolean implementation,boolean typeDefinition,boolean definition) {}
}

package com.wynk.codecontext.index;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.wynk.codecontext.config.CodeContextProperties;
import com.wynk.codecontext.model.RepositoryRecord;
import com.wynk.codecontext.repo.GitRepositoryManager;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Indexes parser symbols and embedding chunks for one source file. */
public final class FileChunkIndexer {
    private final JdbcTemplate jdbc;
    private final CodeContextProperties props;
    private final EmbeddingModel embeddings;

    public FileChunkIndexer(JdbcTemplate jdbc, CodeContextProperties props, EmbeddingModel embeddings) {
        this.jdbc = jdbc;
        this.props = props;
        this.embeddings = embeddings;
    }

    public void copyUnchangedFiles(UUID previous, UUID next) {
        jdbc.update("""
INSERT INTO code_nodes(generation_id,node_type,symbol,qualified_name,file_path,start_line,end_line,language,metadata)
          SELECT ?,old.node_type,old.symbol,old.qualified_name,old.file_path,old.start_line,old.end_line,old.language,old.metadata
          FROM code_nodes old JOIN generation_files prev_file ON prev_file.generation_id=old.generation_id AND prev_file.file_path=old.file_path
          WHERE old.generation_id=? AND NOT jsonb_exists(old.metadata,'id') AND EXISTS(SELECT 1 FROM generation_files nf WHERE nf.generation_id=? AND nf.file_path=old.file_path AND nf.blob_sha=prev_file.blob_sha)""", next, previous, next);
        jdbc.update("""
INSERT INTO code_chunks(generation_id,file_path,symbol,start_line,end_line,content_hash,embedding,content)
          SELECT ?,old.file_path,old.symbol,old.start_line,old.end_line,old.content_hash,old.embedding,old.content FROM code_chunks old
          JOIN generation_files prev_file ON prev_file.generation_id=old.generation_id AND prev_file.file_path=old.file_path
          JOIN generation_files nf ON nf.generation_id=? AND nf.file_path=old.file_path AND nf.blob_sha=prev_file.blob_sha WHERE old.generation_id=?""", next, next, previous);
        jdbc.update("""
INSERT INTO code_edges(generation_id,source_node,target_node,edge_type,evidence,confidence)
          SELECT ?,ns.id,nt.id,e.edge_type,e.evidence,e.confidence FROM code_edges e
          JOIN code_nodes os ON os.id=e.source_node JOIN code_nodes ot ON ot.id=e.target_node
          JOIN code_nodes ns ON ns.generation_id=? AND ns.file_path=os.file_path AND ns.qualified_name=os.qualified_name AND ns.start_line=os.start_line
          JOIN code_nodes nt ON nt.generation_id=? AND nt.file_path=ot.file_path AND nt.qualified_name=ot.qualified_name AND nt.start_line=ot.start_line
          WHERE e.generation_id=? AND NOT jsonb_exists(os.metadata,'id') AND NOT jsonb_exists(ot.metadata,'id') ON CONFLICT DO NOTHING""", next, next, next, previous);
    }

    public void indexFile(RepositoryRecord repo, UUID gen, GitRepositoryManager.SourceFile file, UUID previous,
                          EmbeddingSpace space, boolean embeddingsRequired) throws Exception {
        String ext = file.path().contains(".") ? file.path().substring(file.path().lastIndexOf('.') + 1) : "";
        List<Symbol> symbols = new ArrayList<>();
        if (ext.equals("java")) try {
            var cu = StaticJavaParser.parse(file.content());
            var sourceText = new JavaSourceText(file.content());
            for (var c : cu.findAll(ClassOrInterfaceDeclaration.class)) {
                var text = sourceText.classHeader(c);
                symbols.add(new Symbol("CLASS", c.getNameAsString(), c.getFullyQualifiedName().orElse(c.getNameAsString()),
                        line(c.getBegin()), line(c.getEnd()), text.text(), text.firstLine(), null, text.startOffset(), text.endOffset()));
            }
            for (var m : cu.findAll(MethodDeclaration.class)) {
                var text = sourceText.definition(m);
                symbols.add(new Symbol("METHOD", m.getNameAsString(), m.getSignature().asString(), line(m.getBegin()), line(m.getEnd()),
                        text.text(), text.firstLine(), JavaSourceText.ownerOf(m), text.startOffset(), text.endOffset()));
            }
            for (var c : cu.findAll(com.github.javaparser.ast.body.ConstructorDeclaration.class)) {
                var text = sourceText.definition(c);
                symbols.add(new Symbol("CONSTRUCTOR", c.getNameAsString(), c.getSignature().asString(), line(c.getBegin()), line(c.getEnd()),
                        text.text(), text.firstLine(), JavaSourceText.ownerOf(c), text.startOffset(), text.endOffset()));
            }
        } catch (RuntimeException ignored) {
            symbols.clear();
        }
        if (!ext.equals("java")) for (var declaration : StructuralSourceChunks.parse(ext, file.content(), file.path())) {
            var source = declaration.source();
            symbols.add(new Symbol(declaration.kind(), declaration.name(), declaration.signature(), source.firstLine(), source.lastLine(),
                    source.text(), source.firstLine(), declaration.owner(), source.startOffset(), source.endOffset()));
        }
        if (symbols.isEmpty()) {
            symbols.add(new Symbol("FILE", file.path(), file.path(), 1, Math.max(1, (int) file.content().lines().count()), file.content()));
        }
        for (Symbol symbol : symbols) {
            jdbc.queryForObject("""
                INSERT INTO code_nodes(generation_id,node_type,symbol,qualified_name,file_path,start_line,end_line,language,metadata)
                VALUES(?,?,?,?,?,?,?,?,jsonb_build_object('blobSha',?,'provenance','PARSER','evidenceExact',false)) RETURNING id
                """, Long.class, gen, symbol.type, symbol.name, symbol.qualified, file.path(), symbol.start, symbol.end, ext, file.blobSha());
        }
        if (!embeddingsRequired) return;
        var chunkSymbols = new ArrayList<>(symbols.stream().filter(s -> s.owner == null).toList());
        var declarations = symbols.stream().filter(s -> s.owner != null).map(s -> new TinyChunkGroups.Definition(s.type, s.qualified, s.owner,
                new JavaSourceText.Slice(s.text, s.textStart, s.textStart + (int) s.text.lines().count() - 1, s.offsetStart, s.offsetEnd))).toList();
        for (var group : TinyChunkGroups.merge(file.content(), declarations, props.maxChunkChars())) {
            var first = group.members().getFirst();
            var text = group.source();
            chunkSymbols.add(new Symbol(group.members().size() == 1 ? first.kind() : "METHODS", group.signatures(), group.signatures(),
                    text.firstLine(), text.lastLine(), text.text(), text.firstLine(), first.owner(), text.startOffset(), text.endOffset()));
        }
        for (Symbol symbol : chunkSymbols) {
            var chunks = symbol.type.equals("FILE")
                    ? DocumentChunks.split(file.path(), symbol.text, symbol.textStart, props.maxChunkChars()).stream()
                    .map(piece -> new Chunk(piece.text(), piece.firstLine(), piece.lastLine())).toList()
                    : split(symbol.text, symbol.textStart, props.maxChunkChars());
            String header = "repo: " + repo.key() + " | file: " + file.path() + "\n"
                    + (symbol.owner == null ? "" : "class: " + symbol.owner + "\n")
                    + symbol.type.toLowerCase() + ": " + symbol.qualified + "\n---\n";
            chunks = chunks.stream().flatMap(part -> EmbeddingInputChunks.split(part.text, part.start, part.end, header, space.contextTokens()).stream())
                    .map(part -> new Chunk(part.text(), part.firstLine(), part.lastLine())).toList();
            for (Chunk part : chunks) {
                String chunk = header + part.text;
                String hash = sha256(chunk);
                if (previous != null && jdbc.update("""
INSERT INTO code_chunks(generation_id,file_path,symbol,start_line,end_line,content_hash,embedding,content)
SELECT ?,?,?,?,?,?,old.embedding,? FROM code_chunks old JOIN index_generations g ON g.id=old.generation_id
WHERE old.generation_id=? AND g.repository_id=? AND g.embedding_fingerprint=? AND old.file_path=?
  AND old.content_hash=? AND old.content=? AND old.embedding IS NOT NULL
ON CONFLICT DO NOTHING
""", gen, file.path(), symbol.qualified, part.start, part.end, hash, chunk, previous, repo.id(), space.fingerprint(), file.path(), hash, chunk) == 1) {
                    continue;
                }
                float[] vector = embeddings.embed(chunk);
                if (vector.length != props.embeddingDimensions()) {
                    throw new IllegalStateException("embedding dimension mismatch: expected " + props.embeddingDimensions() + " got " + vector.length);
                }
                jdbc.update("INSERT INTO code_chunks(generation_id,file_path,symbol,start_line,end_line,content_hash,embedding,content) VALUES(?,?,?,?,?,?,?::vector,?) ON CONFLICT DO NOTHING",
                        gen, file.path(), symbol.qualified, part.start, part.end, hash, vectorLiteral(vector), chunk);
            }
        }
    }

    private static int line(Optional<com.github.javaparser.Position> p) {
        return p.map(x -> x.line).orElse(1);
    }

    private static List<Chunk> split(String text, int startLine, int maxChars) {
        return DocumentChunks.split("chunk", text, startLine, maxChars).stream()
                .map(piece -> new Chunk(piece.text(), piece.firstLine(), piece.lastLine())).toList();
    }

    private static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String vectorLiteral(float[] v) {
        return "[" + String.join(",", java.util.stream.IntStream.range(0, v.length).mapToObj(i -> Float.toString(v[i])).toList()) + "]";
    }

    private record Symbol(String type, String name, String qualified, int start, int end, String text, int textStart,
                          String owner, int offsetStart, int offsetEnd) {
        private Symbol(String type, String name, String qualified, int start, int end, String text) {
            this(type, name, qualified, start, end, text, start, null, -1, -1);
        }
    }

    private record Chunk(String text, int start, int end) {}
}

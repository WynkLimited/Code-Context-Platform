package com.wynk.codecontext.query;

import com.wynk.codecontext.model.RepositoryRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shared structural and semantic neighbor lookups. */
@Service
public class GraphQueries {
    private final JdbcTemplate jdbc;

    public GraphQueries(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> neighborRows(RepositoryRecord repository, UUID generation, String symbol) {
        return neighborRows(repository,generation,symbol,MixedGraphTraversal.Direction.BOTH);
    }

    public List<Map<String, Object>> neighborRows(RepositoryRecord repository,UUID generation,String symbol,
                                                  MixedGraphTraversal.Direction direction) {
        if (symbol == null || symbol.isBlank() || symbol.length() > 512) {
            throw new IllegalArgumentException("invalid symbol query");
        }
        String like = "%" + symbol + "%";
        boolean outbound=direction!=MixedGraphTraversal.Direction.INBOUND;
        boolean inbound=direction!=MixedGraphTraversal.Direction.OUTBOUND;
        return jdbc.queryForList("""
SELECT r.owner||'/'||r.name AS repository,g.commit_sha AS commit,source.symbol AS from_symbol,target.symbol AS to_symbol,e.edge_type,e.evidence,e.confidence,source.file_path,source.start_line
          FROM code_edges e JOIN code_nodes source ON source.id=e.source_node AND source.generation_id=e.generation_id JOIN code_nodes target ON target.id=e.target_node AND target.generation_id=e.generation_id
          JOIN index_generations g ON g.id=e.generation_id JOIN repositories r ON r.id=g.repository_id WHERE g.repository_id=? AND g.id=? AND ((? AND coalesce(source.qualified_name,'') ILIKE ?) OR (? AND coalesce(target.qualified_name,'') ILIKE ?))
        UNION ALL
        SELECT r.owner||'/'||r.name AS repository,g.commit_sha AS commit,caller.symbol_key AS from_symbol,target.symbol_key AS to_symbol,'SEMANTIC_'||edge.resolution_status AS edge_type,
               edge.evidence,edge.confidence,site.file_path,site.start_line
          FROM semantic_call_edges edge
          JOIN semantic_symbols caller ON caller.id=edge.caller_symbol_id AND caller.generation_id=edge.generation_id
          LEFT JOIN semantic_symbols target ON target.id=edge.target_symbol_id AND target.generation_id=edge.generation_id
          JOIN semantic_call_sites site ON site.id=edge.call_site_id AND site.generation_id=edge.generation_id
          JOIN index_generations g ON g.id=edge.generation_id JOIN repositories r ON r.id=g.repository_id
         WHERE g.repository_id=? AND g.id=? AND ((? AND caller.symbol_key ILIKE ?) OR (? AND coalesce(target.symbol_key,'') ILIKE ?))
        ORDER BY file_path,start_line,from_symbol,to_symbol,edge_type,evidence,confidence
        LIMIT 201""", repository.id(), generation, outbound, like, inbound, like, repository.id(), generation, outbound, like, inbound, like);
    }
}

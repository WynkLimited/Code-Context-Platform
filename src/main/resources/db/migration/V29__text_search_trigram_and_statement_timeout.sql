-- Symbol substring search uses ILIKE '%…%'; enable trigram indexes for that path.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE INDEX IF NOT EXISTS code_nodes_symbol_trgm_idx
    ON code_nodes USING gin (symbol gin_trgm_ops);

CREATE INDEX IF NOT EXISTS code_nodes_qualified_trgm_idx
    ON code_nodes USING gin (qualified_name gin_trgm_ops)
    WHERE qualified_name IS NOT NULL;

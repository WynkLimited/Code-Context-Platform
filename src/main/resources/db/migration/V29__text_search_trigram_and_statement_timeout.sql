-- Symbol substring search uses ILIKE '%…%'; enable trigram indexes for that path.
-- Prefer public so schema-isolated migrations can resolve a stable operator class even when
-- an earlier isolated schema already created the database-wide extension elsewhere.
CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;

DO $v29$
DECLARE
    ext_schema text;
BEGIN
    SELECT n.nspname
      INTO ext_schema
      FROM pg_extension e
      JOIN pg_namespace n ON n.oid = e.extnamespace
     WHERE e.extname = 'pg_trgm';
    IF ext_schema IS NULL THEN
        RAISE EXCEPTION 'pg_trgm extension is required before trigram indexes can be created';
    END IF;
    EXECUTE format(
        'CREATE INDEX IF NOT EXISTS code_nodes_symbol_trgm_idx ON code_nodes USING gin (symbol %I.gin_trgm_ops)',
        ext_schema);
    EXECUTE format(
        'CREATE INDEX IF NOT EXISTS code_nodes_qualified_trgm_idx ON code_nodes USING gin (qualified_name %I.gin_trgm_ops) WHERE qualified_name IS NOT NULL',
        ext_schema);
END
$v29$;

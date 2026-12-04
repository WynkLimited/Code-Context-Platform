ALTER TABLE index_generations
    ADD COLUMN generation_manifest jsonb;

COMMENT ON COLUMN index_generations.generation_manifest IS
    'Versioned fingerprints for indexer families used to decide reuse and background rebuilds.';

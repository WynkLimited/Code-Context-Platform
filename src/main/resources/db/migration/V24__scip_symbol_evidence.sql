ALTER TABLE index_generations ADD COLUMN scip_fingerprint text;
ALTER TABLE semantic_symbols DROP CONSTRAINT semantic_symbols_symbol_kind_check;
ALTER TABLE semantic_symbols ADD CONSTRAINT semantic_symbols_symbol_kind_check
    CHECK (symbol_kind IN ('METHOD','CONSTRUCTOR','EXTERNAL_METHOD','EXTERNAL_CONSTRUCTOR','SCIP'));

CREATE TABLE symbol_occurrences (
    generation_id uuid NOT NULL REFERENCES index_generations(id) ON DELETE CASCADE,
    symbol_id bigint NOT NULL REFERENCES semantic_symbols(id) ON DELETE CASCADE,
    file_path text NOT NULL,
    start_line integer NOT NULL CHECK (start_line>=0),
    start_column integer NOT NULL CHECK (start_column>=0),
    end_line integer NOT NULL,
    end_column integer NOT NULL CHECK (end_column>=0),
    position_encoding text NOT NULL,
    roles integer NOT NULL,
    PRIMARY KEY(generation_id,symbol_id,file_path,start_line,start_column,end_line,end_column,roles),
    CHECK ((end_line,end_column)>=(start_line,start_column))
);

CREATE TABLE semantic_symbol_relationships (
    generation_id uuid NOT NULL REFERENCES index_generations(id) ON DELETE CASCADE,
    source_symbol bigint NOT NULL REFERENCES semantic_symbols(id) ON DELETE CASCADE,
    target_symbol bigint NOT NULL REFERENCES semantic_symbols(id) ON DELETE CASCADE,
    reference_link boolean NOT NULL,
    implementation_link boolean NOT NULL,
    type_definition_link boolean NOT NULL,
    definition_link boolean NOT NULL,
    PRIMARY KEY(generation_id,source_symbol,target_symbol,reference_link,implementation_link,type_definition_link,definition_link)
);

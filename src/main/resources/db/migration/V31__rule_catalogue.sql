CREATE TABLE rule_catalogue (
    rule_key text PRIMARY KEY,
    owner text NOT NULL,
    version text NOT NULL,
    title text NOT NULL,
    status text NOT NULL CHECK (status IN ('ACTIVE', 'DISABLED', 'RETIRED')),
    source_path text,
    precision_samples integer NOT NULL DEFAULT 0 CHECK (precision_samples >= 0),
    precision_true_positives integer NOT NULL DEFAULT 0 CHECK (precision_true_positives >= 0),
    precision_false_positives integer NOT NULL DEFAULT 0 CHECK (precision_false_positives >= 0),
    evidence jsonb NOT NULL DEFAULT '{}'::jsonb,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (precision_true_positives + precision_false_positives <= precision_samples)
);

CREATE INDEX rule_catalogue_status_idx ON rule_catalogue(status, rule_key);
CREATE INDEX rule_catalogue_source_idx ON rule_catalogue(source_path) WHERE source_path IS NOT NULL;

COMMENT ON TABLE rule_catalogue IS
    'Curated applicable-rule catalogue with owner, version and precision sample denominators for review/writing agents.';

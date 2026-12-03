CREATE TABLE provider_review_metadata (
    repository_id uuid NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    repository_revision bigint NOT NULL,
    pull_number bigint NOT NULL CHECK (pull_number >= 1),
    kind text NOT NULL CHECK (kind IN ('PULL', 'ISSUE', 'REVIEW', 'INCIDENT')),
    field_key text NOT NULL CHECK (char_length(field_key) BETWEEN 1 AND 64),
    field_value text NOT NULL CHECK (char_length(field_value) <= 8192),
    evidence jsonb NOT NULL DEFAULT '{}'::jsonb,
    ingested_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (repository_id, repository_revision, pull_number, kind, field_key)
);

CREATE INDEX provider_review_metadata_pull_idx
    ON provider_review_metadata(repository_id, pull_number, kind);

COMMENT ON TABLE provider_review_metadata IS
    'Optional CCP-25-approved provider PR/issue/review field projections. Empty until policy enables ingestion; never stores unapproved fields.';

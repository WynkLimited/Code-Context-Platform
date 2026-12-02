ALTER TABLE index_generations
    ADD COLUMN text_ready boolean NOT NULL DEFAULT false,
    ADD COLUMN symbols_ready boolean NOT NULL DEFAULT false,
    ADD COLUMN contracts_ready boolean NOT NULL DEFAULT false,
    ADD COLUMN embeddings_ready boolean NOT NULL DEFAULT false;

UPDATE index_generations
SET text_ready=true,symbols_ready=true,contracts_ready=true,embeddings_ready=true
WHERE published OR snapshot_ready;

CREATE INDEX index_generations_staged_commit_idx
    ON index_generations(repository_id,repository_revision,commit_sha,generation DESC)
    WHERE text_ready OR symbols_ready OR contracts_ready OR embeddings_ready;

CREATE TABLE generation_readiness_events (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    generation_id uuid NOT NULL REFERENCES index_generations(id) ON DELETE CASCADE,
    capability text NOT NULL CHECK (capability IN ('TEXT','SYMBOLS','CONTRACTS','EMBEDDINGS')),
    ready_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(generation_id,capability)
);

ALTER TABLE index_jobs ADD COLUMN requested_ref text;

CREATE TABLE snapshot_git_references (
    repository_id uuid NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    repository_revision bigint NOT NULL,
    git_ref text NOT NULL CHECK (git_ref LIKE 'refs/heads/%' OR git_ref LIKE 'refs/tags/%'),
    commit_sha text NOT NULL CHECK (commit_sha ~ '^[a-f0-9]{40}$'),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(repository_id,repository_revision,git_ref)
);

CREATE INDEX snapshot_git_reference_commit_idx
    ON snapshot_git_references(repository_id,repository_revision,commit_sha);

INSERT INTO snapshot_git_references(repository_id,repository_revision,git_ref,commit_sha)
SELECT r.id,r.configuration_revision,'refs/heads/'||r.default_branch,g.commit_sha
FROM repositories r JOIN index_generations g ON g.repository_id=r.id AND g.repository_revision=r.configuration_revision
WHERE r.enabled AND g.published AND g.commit_sha ~ '^[a-f0-9]{40}$';

CREATE TABLE snapshot_pull_requests (
    repository_id uuid NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    repository_revision bigint NOT NULL,
    pull_number bigint NOT NULL CHECK (pull_number>0),
    base_commit text NOT NULL CHECK (base_commit ~ '^[a-f0-9]{40}$'),
    head_commit text NOT NULL CHECK (head_commit ~ '^[a-f0-9]{40}$'),
    merge_base text CHECK (merge_base ~ '^[a-f0-9]{40}$'),
    state text NOT NULL CHECK (state IN ('OPEN','CLOSED','AMBIGUOUS')),
    provider_updated_at timestamptz NOT NULL,
    PRIMARY KEY(repository_id,repository_revision,pull_number)
);

CREATE INDEX snapshot_pull_requests_open_idx
    ON snapshot_pull_requests(repository_id,repository_revision)
    WHERE state='OPEN';

ALTER TABLE index_jobs ADD COLUMN requested_pull_number bigint CHECK (requested_pull_number>0);

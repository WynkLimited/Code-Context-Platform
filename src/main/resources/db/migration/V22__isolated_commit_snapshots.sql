ALTER TABLE index_jobs ADD COLUMN isolated_snapshot boolean NOT NULL DEFAULT false;

ALTER TABLE index_generations
    ADD COLUMN isolated_snapshot boolean NOT NULL DEFAULT false,
    ADD COLUMN snapshot_ready boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT index_generation_snapshot_state CHECK (
        (NOT isolated_snapshot OR NOT published) AND (NOT snapshot_ready OR isolated_snapshot)
    );

CREATE INDEX index_generations_commit_snapshot_idx
    ON index_generations(repository_id, repository_revision, commit_sha, generation DESC)
    WHERE snapshot_ready OR published;

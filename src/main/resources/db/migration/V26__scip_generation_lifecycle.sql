-- Durable SCIP generation requests and occurrence-to-call provenance.
-- Trusted CI producers or isolated workers fulfill requests; the platform never
-- executes repository-controlled Maven/Gradle builds to produce artifacts.

CREATE TABLE scip_generation_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  repository_id uuid NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
  commit_sha text NOT NULL CHECK (commit_sha ~ '^[0-9a-f]{40}$'),
  trigger_job_id uuid REFERENCES index_jobs(id) ON DELETE SET NULL,
  producer text NOT NULL CHECK (producer IN ('EXTERNAL_CI','ISOLATED_WORKER')),
  state text NOT NULL CHECK (state IN ('QUEUED','REQUESTED','READY','INGESTED','FAILED','OBSOLETE')),
  attempt integer NOT NULL DEFAULT 0,
  available_at timestamptz NOT NULL DEFAULT now(),
  artifact_sha256 text,
  dependency_fingerprint text,
  error text,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (repository_id, commit_sha)
);

CREATE INDEX scip_generation_pending_idx
  ON scip_generation_requests(available_at)
  WHERE state IN ('QUEUED','REQUESTED');

CREATE INDEX scip_generation_ready_idx
  ON scip_generation_requests(repository_id, commit_sha)
  WHERE state IN ('READY','INGESTED');

ALTER TABLE index_generations
  ADD COLUMN scip_dependency_fingerprint text;

CREATE TABLE semantic_file_fingerprints (
  generation_id uuid NOT NULL REFERENCES index_generations(id) ON DELETE CASCADE,
  file_path text NOT NULL,
  source_blob text NOT NULL,
  analyzer_version text NOT NULL,
  classpath_fingerprint text NOT NULL,
  PRIMARY KEY (generation_id, file_path)
);

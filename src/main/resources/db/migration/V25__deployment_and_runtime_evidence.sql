CREATE TABLE deployments (
    id uuid PRIMARY KEY,
    repository_id uuid NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    repository_revision bigint NOT NULL,
    service text NOT NULL,
    environment text NOT NULL,
    commit_sha text NOT NULL CHECK (commit_sha ~ '^[a-f0-9]{40}$'),
    artifact_digest text NOT NULL CHECK (artifact_digest ~ '^sha256:[a-f0-9]{64}$'),
    started_at timestamptz NOT NULL,
    ended_at timestamptz CHECK (ended_at>started_at),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    job_id uuid REFERENCES index_jobs(id) ON DELETE SET NULL
);

CREATE INDEX deployments_service_history_idx ON deployments(repository_id,environment,service,started_at DESC);
CREATE INDEX deployments_active_source_idx
    ON deployments(repository_id,repository_revision,commit_sha) WHERE ended_at IS NULL;

CREATE TABLE runtime_observations (
    id uuid PRIMARY KEY,
    source_deployment uuid NOT NULL REFERENCES deployments(id) ON DELETE CASCADE,
    destination_deployment uuid NOT NULL REFERENCES deployments(id) ON DELETE CASCADE,
    kind text NOT NULL CHECK (kind IN ('HTTP_ROUTE','KAFKA_TOPIC','SERVICE')),
    destination text NOT NULL,
    window_start timestamptz NOT NULL,
    window_end timestamptz NOT NULL CHECK (window_end>window_start),
    event_count bigint NOT NULL CHECK (event_count>=0),
    evidence_key text NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX runtime_observations_source_idx ON runtime_observations(source_deployment,window_end DESC,id);
CREATE INDEX runtime_observations_destination_idx ON runtime_observations(destination_deployment,window_end DESC,id);
CREATE INDEX runtime_observations_retention_idx ON runtime_observations(window_end);

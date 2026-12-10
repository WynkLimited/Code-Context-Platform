-- Historical observations retain unknown method and historical releases retain unknown health.
ALTER TABLE runtime_observations ADD COLUMN http_method text
    CHECK (http_method IS NULL OR kind='HTTP_ROUTE' AND http_method IN ('GET','POST','PUT','PATCH','DELETE','HEAD','OPTIONS'));

CREATE TABLE deployment_health_events (
    id uuid PRIMARY KEY,
    deployment_id uuid NOT NULL REFERENCES deployments(id) ON DELETE CASCADE,
    outcome text NOT NULL CHECK (outcome IN ('GOOD','FAILED')),
    observed_at timestamptz NOT NULL,
    evidence_key text NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (deployment_id,observed_at)
);
CREATE INDEX deployment_health_history_idx ON deployment_health_events(deployment_id,observed_at DESC);

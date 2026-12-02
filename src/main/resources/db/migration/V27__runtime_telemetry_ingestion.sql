-- Durable checkpoints for scheduled OpenTelemetry service-graph ingestion.
CREATE TABLE runtime_ingestion_checkpoints (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  environment text NOT NULL,
  prometheus_query text NOT NULL,
  window_start timestamptz NOT NULL,
  window_end timestamptz NOT NULL,
  state text NOT NULL CHECK (state IN ('QUEUED','RUNNING','SUCCEEDED','FAILED')),
  attempt integer NOT NULL DEFAULT 0,
  available_at timestamptz NOT NULL DEFAULT now(),
  observations_accepted integer NOT NULL DEFAULT 0,
  observations_rejected integer NOT NULL DEFAULT 0,
  evidence_digest text,
  error text,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (environment, window_start, window_end)
);

CREATE INDEX runtime_ingestion_pending_idx
  ON runtime_ingestion_checkpoints(available_at)
  WHERE state IN ('QUEUED','RUNNING');

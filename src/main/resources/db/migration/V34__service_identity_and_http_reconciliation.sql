-- Service identity registry, environment-scoped aliases, telemetry coverage,
-- and reconciled HTTP service-to-service edges (Section 4 / CCP-08, CCP-09, CCP-10).

CREATE TABLE services (
    id uuid PRIMARY KEY,
    name text NOT NULL,
    repository_id uuid NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    module_path text NOT NULL DEFAULT '',
    owner_team text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (repository_id, name, module_path)
);
CREATE INDEX services_name_idx ON services(lower(name));

CREATE TABLE service_aliases (
    id uuid PRIMARY KEY,
    service_id uuid NOT NULL REFERENCES services(id) ON DELETE CASCADE,
    alias_type text NOT NULL CHECK (alias_type IN (
        'SPRING_APP_NAME','QUARKUS_APP_NAME','K8S_SERVICE','K8S_DNS','INGRESS_HOST',
        'FEIGN_NAME','OTEL_SERVICE_NAME','DEPLOY_SERVICE','CONFIG_BASE_URL','CODECONTEXT_YAML')),
    alias text NOT NULL,
    environment text NOT NULL DEFAULT '*',
    source text NOT NULL,
    confidence double precision NOT NULL CHECK (confidence >= 0.0 AND confidence <= 1.0),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (service_id, alias_type, alias, environment)
);
CREATE INDEX service_aliases_lookup_idx ON service_aliases(lower(alias), environment);

CREATE TABLE telemetry_coverage (
    id uuid PRIMARY KEY,
    repository_id uuid NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    service text NOT NULL,
    environment text NOT NULL,
    window_start timestamptz NOT NULL,
    window_end timestamptz NOT NULL,
    instrumented boolean NOT NULL,
    observation_count bigint NOT NULL DEFAULT 0,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (repository_id, service, environment, window_start, window_end)
);
CREATE INDEX telemetry_coverage_window_idx ON telemetry_coverage(repository_id, service, environment, window_end DESC);

CREATE TABLE http_edge_evidence (
    id uuid PRIMARY KEY,
    environment text NOT NULL,
    caller_repository_id uuid REFERENCES repositories(id) ON DELETE CASCADE,
    callee_repository_id uuid REFERENCES repositories(id) ON DELETE CASCADE,
    caller_service text NOT NULL,
    callee_service text NOT NULL,
    http_method text NOT NULL,
    route_template text NOT NULL,
    source_kind text NOT NULL CHECK (source_kind IN ('STATIC_CODE','OTEL_TELEMETRY','CONFIG_ALIAS','GATEWAY_ROUTE')),
    provenance text NOT NULL CHECK (provenance IN ('EXACT','DERIVED','INFERRED','OBSERVED')),
    confidence double precision NOT NULL CHECK (confidence >= 0.0 AND confidence <= 1.0),
    caller_file text,
    caller_line integer,
    caller_symbol text,
    callee_file text,
    callee_line integer,
    evidence_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    observed_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (environment, caller_service, callee_service, http_method, route_template, source_kind)
);

CREATE TABLE service_edges (
    id uuid PRIMARY KEY,
    environment text NOT NULL,
    caller_repository_id uuid REFERENCES repositories(id) ON DELETE CASCADE,
    callee_repository_id uuid REFERENCES repositories(id) ON DELETE CASCADE,
    caller_service text NOT NULL,
    callee_service text NOT NULL,
    http_method text NOT NULL,
    route_template text NOT NULL,
    state text NOT NULL CHECK (state IN (
        'CONFIRMED','OBSERVED_ONLY','STATIC_ONLY_ACTIVE_UNKNOWN','PROBABLY_DEAD','INFERRED')),
    static_provenance text CHECK (static_provenance IS NULL OR static_provenance IN ('EXACT','DERIVED','INFERRED')),
    confidence double precision NOT NULL CHECK (confidence >= 0.0 AND confidence <= 1.0),
    observed_rps double precision NOT NULL DEFAULT 0.0,
    first_seen timestamptz,
    last_seen timestamptz,
    caller_file text,
    caller_line integer,
    caller_symbol text,
    callee_file text,
    callee_line integer,
    evidence_json jsonb NOT NULL DEFAULT '{}'::jsonb,
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (environment, caller_service, callee_service, http_method, route_template)
);
CREATE INDEX service_edges_caller_idx ON service_edges(caller_repository_id, environment, caller_service);
CREATE INDEX service_edges_callee_idx ON service_edges(callee_repository_id, environment, callee_service);

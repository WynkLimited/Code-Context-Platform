-- Repository service identities and environment-scoped aliases.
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

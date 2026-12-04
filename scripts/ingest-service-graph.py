#!/usr/bin/env python3
"""Import bounded Prometheus range results from the OpenTelemetry service graph."""

import argparse
import datetime as dt
import decimal
import hashlib
import json
import os
from pathlib import Path
import re
import sys
import urllib.request
import uuid


METRIC = "traces_service_graph_request_total"
LIMIT = 4 * 1024 * 1024


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def read_json(path):
    with Path(path).open("rb") as source:
        data = source.read(LIMIT + 1)
    if len(data) > LIMIT:
        raise ValueError("input exceeds 4 MiB")
    return json.loads(data)


def timestamp(value):
    return dt.datetime.fromtimestamp(value, dt.timezone.utc).isoformat()


def normalize(series, repositories):
    labels = series["metric"]
    if labels.get("__name__") != METRIC:
        raise ValueError("unexpected metric")
    source = str(uuid.UUID(labels["client_deployment_id"]))
    destination = str(uuid.UUID(labels["server_deployment_id"]))
    repository = repositories[source]
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository):
        raise ValueError("invalid repository mapping")
    samples = series["values"]
    if not 2 <= len(samples) <= 3601:
        raise ValueError("counter window requires two or more samples")
    readings = [(float(ts), decimal.Decimal(value)) for ts, value in samples]
    for (start, count), (end, next_count) in zip(readings, readings[1:]):
        if (end <= start or not count.is_finite() or not next_count.is_finite() or
                count < 0 or next_count < count):
            raise ValueError("invalid counter order or reset in window")
    first, first_count = readings[0]
    last, last_count = readings[-1]
    count = last_count - first_count
    if last - first > 3600 or count != count.to_integral_value() or count > 2**63 - 1:
        raise ValueError("invalid counter count or window")
    # Hash the series identity. Persist only the evidence dimensions the platform uses.
    series_key = hashlib.sha256(json.dumps(labels, sort_keys=True).encode()).hexdigest()
    start, end = timestamp(first), timestamp(last)
    identity = uuid.uuid5(uuid.NAMESPACE_URL, f"{repository}:{series_key}:{start}:{end}")
    observation = {
        "sourceDeployment": source, "destinationDeployment": destination,
        "kind": "SERVICE", "destination": "", "windowStart": start, "windowEnd": end,
        "eventCount": int(count), "evidenceKey": f"otel-service-graph:{series_key}",
    }
    return repository, identity, observation


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("matrix", help="Prometheus query_range JSON for the service graph counter")
    parser.add_argument("deployments", help="Deployment UUID to repository JSON mapping")
    parser.add_argument("--url", help="Platform HTTP origin. Omit for a dry run.")
    args = parser.parse_args()
    document = read_json(args.matrix)
    if document["status"] != "success" or document["data"]["resultType"] != "matrix":
        parser.error("input must be a successful Prometheus range query")
    mapping = read_json(args.deployments)
    observations = {}
    rejected = 0
    for series in document["data"]["result"]:
        try:
            repository, identity, evidence = normalize(series, mapping)
        except (ValueError, KeyError, TypeError, decimal.DecimalException):
            rejected += 1
            continue
        key = (repository, identity)
        if key in observations and observations[key] != evidence:
            parser.error("conflicting values for an identical counter series and window")
        observations[key] = evidence

    opener = urllib.request.build_opener(NoRedirect())
    token = os.environ.get("CCP_RUNTIME_ADMIN_KEY")
    if args.url and not token:
        parser.error("set CCP_RUNTIME_ADMIN_KEY to submit observations")
    for (repository, identity), evidence in observations.items():
        if not args.url:
            print(json.dumps({"repository": repository, "id": str(identity), **evidence}))
            continue
        origin = args.url.rstrip("/")
        request = urllib.request.Request(
            f"{origin}/api/repositories/{repository}/runtime-observations/{identity}",
            data=json.dumps(evidence).encode(), method="PUT",
            headers={"Content-Type": "application/json", "X-API-Key": token},
        )
        with opener.open(request, timeout=8):
            pass
    print(f"{len(observations)} accepted windows, {rejected} rejected windows", file=sys.stderr)
    return 1 if rejected else 0


if __name__ == "__main__":
    sys.exit(main())

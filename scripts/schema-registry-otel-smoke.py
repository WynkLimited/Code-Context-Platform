#!/usr/bin/env python3
"""Configured-URL smoke for Schema Registry / Prometheus adapters. Not live acceptance evidence."""
from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request


def probe(url: str, timeout: float) -> dict:
    if not url:
        return {"status": "UNCONFIGURED"}
    req = urllib.request.Request(url, method="GET")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return {"status": "REACHABLE", "http": resp.status}
    except urllib.error.HTTPError as e:
        return {"status": "HTTP_ERROR", "http": e.code}
    except Exception as e:  # noqa: BLE001 — surface class only
        return {"status": "UNAVAILABLE", "error": e.__class__.__name__}


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--schema-registry-url", default=os.environ.get("CODE_CONTEXT_SCHEMA_REGISTRY_URL", ""))
    ap.add_argument("--prometheus-url", default=os.environ.get("CODE_CONTEXT_RUNTIME_PROMETHEUS_URL", ""))
    ap.add_argument("--timeout", type=float, default=5.0)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args(argv)
    report = {
        "schemaRegistry": {"urlConfigured": bool(args.schema_registry_url)},
        "prometheus": {"urlConfigured": bool(args.prometheus_url)},
    }
    if args.dry_run:
        print(json.dumps(report, indent=2))
        return 0
    report["schemaRegistry"].update(probe(args.schema_registry_url, args.timeout))
    report["prometheus"].update(probe(args.prometheus_url, args.timeout))
    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())

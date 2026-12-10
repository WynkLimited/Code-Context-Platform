"""Regression coverage for the scoped MCP performance driver."""
import contextlib
import io
import json
import runpy
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

MODULE = runpy.run_path(str(Path(__file__).resolve().parents[1] / "mcp-tool-latency-probe.py"))


class LatencyProbeTest(unittest.TestCase):
    def test_classifies_response_coverage_before_measuring_success(self):
        classify = MODULE["classify"]
        self.assertEqual("incomplete", classify({"result": {"structuredContent": {"status": "NOT_INDEXED"}}}))
        self.assertEqual("ok", classify({"result": {"structuredContent": {"status": "COMPLETE", "results": ["partial words"]}}}))
        self.assertEqual("error", classify({"result": {"structuredContent": {"status": "FAILED"}}}))

    def test_auth_sessions_reused_and_warmup_excluded_from_workload_report(self):
        instances = []

        class Client:
            def __init__(self, url, key, timeout, bearer):
                self.calls = []
                instances.append(self)

            def call(self, name, args):
                self.calls.append((name, args))
                return 500 if len(self.calls) == 1 else 20, "ok", 100

        with tempfile.TemporaryDirectory() as tmp:
            workload = Path(tmp) / "input.json"
            report = Path(tmp) / "report.json"
            workload.write_text(json.dumps({"search": [{"query": "witness"}]}))
            args = ["probe", "--workload", str(workload), "--report", str(report), "--api-key", "unit-only",
                    "-n", "4", "--concurrency", "2", "--warm-passes", "1", "--success-only-p95"]
            with patch.dict(MODULE["main"].__globals__, {"Client": Client}), patch.object(sys, "argv", args):
                with patch.dict("os.environ", {"CCP_MCP_BEARER": ""}), contextlib.redirect_stdout(io.StringIO()):
                    self.assertEqual(0, MODULE["main"]())
            data = json.loads(report.read_text())
            self.assertEqual([3, 3], sorted(len(worker.calls) for worker in instances))
            self.assertEqual(4, data["calls"])
            self.assertEqual([20] * 4, [sample["latencyMs"] for sample in data["samples"]["search"]])

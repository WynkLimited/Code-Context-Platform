"""Dry-run regressions for operational drill and adapter smoke scripts."""
import os
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


class OpsDrillScriptsTest(unittest.TestCase):
    def run_script(self, *args, env=None):
        return subprocess.run(["bash", str(ROOT / "scripts" / args[0]), *args[1:]],
                              env=env or os.environ.copy(), capture_output=True, text=True)

    def test_upgrade_baseline_dry_run(self):
        env = dict(os.environ,
                   UPGRADE_JDBC_URL="jdbc:postgresql://localhost/code_context_test",
                   UPGRADE_DB_USER="u", UPGRADE_DB_PASSWORD="p",
                   BASELINE_SQL=str(ROOT / "scripts" / "tests" / "test_ops_drills.py"),
                   EXPECTED_FLYWAY_HEAD="32", DRY_RUN="1")
        result = self.run_script("upgrade-baseline-drill.sh", env=env)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("dry-run", result.stdout)

    def test_fault_drill_dry_run(self):
        result = self.run_script("fault-drill-local.sh", "zoekt-unreachable", "--dry-run")
        self.assertEqual(0, result.returncode, result.stderr)

    def test_schema_registry_smoke_dry_run(self):
        result = subprocess.run(
            ["python3", str(ROOT / "scripts" / "schema-registry-otel-smoke.py"), "--dry-run"],
            capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("schemaRegistry", result.stdout)


if __name__ == "__main__":
    unittest.main()

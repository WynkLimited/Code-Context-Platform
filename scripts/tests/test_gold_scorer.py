"""CCP-13 synthetic gold scorer regression: ties, multi-gold, clean negatives, unavailable."""
import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
import sys

sys.path.insert(0, str(ROOT / "scripts" / "eval"))
import gold_scorer  # noqa: E402


class GoldScorerTest(unittest.TestCase):
    def test_localization_requires_all_gold_in_top_k(self):
        self.assertTrue(gold_scorer.localization_all_gold(
            ["a", "b", "c", "d", "e"], ["a", "c"], 5))
        self.assertFalse(gold_scorer.localization_all_gold(
            ["a", "b", "c", "d", "e"], ["a", "z"], 5))
        # Ties keep prediction order; sixth gold outside k fails.
        self.assertFalse(gold_scorer.localization_all_gold(
            ["a", "b", "c", "d", "e", "f"], ["a", "f"], 5))

    def test_precision_recall_clean_negative_and_multi_gold(self):
        self.assertEqual((1.0, 1.0, 1.0), gold_scorer.precision_recall([], []))
        p, r, f1 = gold_scorer.precision_recall(["a", "noise"], ["a", "b"])
        self.assertAlmostEqual(0.5, p)
        self.assertAlmostEqual(0.5, r)
        self.assertAlmostEqual(0.5, f1)

    def test_unavailable_excluded_from_metric_mean(self):
        corpus = json.loads((ROOT / "scripts/eval/corpus/synthetic-v1.json").read_text(encoding="utf-8"))
        report = gold_scorer.score_corpus(corpus)
        by_set = {row["set"]: row for row in report["sets"]}
        files = by_set["localization_file"]
        self.assertEqual(3, files["cases"])
        self.assertEqual(2, files["scored"])
        self.assertEqual(1, files["unavailable"])
        self.assertAlmostEqual(0.5, files["value"])
        self.assertEqual("FileAcc@5", files["metric"])
        self.assertAlmostEqual(1.0, by_set["localization_function"]["value"])
        self.assertAlmostEqual(1.0, by_set["rca"]["value"])
        self.assertAlmostEqual(1.0, by_set["qa"]["value"])

    def test_cli_writes_scorecard(self):
        import tempfile
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp) / "scorecard.json"
            code = gold_scorer.main([
                str(ROOT / "scripts/eval/corpus/synthetic-v1.json"),
                "--output", str(out),
            ])
            self.assertEqual(0, code)
            payload = json.loads(out.read_text(encoding="utf-8"))
            self.assertEqual("ccp13-synthetic", payload["corpusId"])
            self.assertEqual(6, len(payload["sets"]))


if __name__ == "__main__":
    unittest.main()

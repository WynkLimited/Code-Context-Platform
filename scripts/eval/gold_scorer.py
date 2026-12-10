#!/usr/bin/env python3
"""Offline gold scorer for CCP-13 synthetic and historical evaluation sets.

External to live MCP request execution. Scores localization, impact, RCA,
review and Q&A predictions against labeled gold with explicit unavailable
handling.
"""
from __future__ import annotations

import argparse
import json
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterable, Sequence


@dataclass(frozen=True)
class ScoreCard:
    set_name: str
    cases: int
    scored: int
    unavailable: int
    metric: str
    value: float | None
    details: dict[str, Any]

    def as_dict(self) -> dict[str, Any]:
        return {
            "set": self.set_name,
            "cases": self.cases,
            "scored": self.scored,
            "unavailable": self.unavailable,
            "metric": self.metric,
            "value": self.value,
            "details": self.details,
        }


def _norm(value: str) -> str:
    return value.strip()


def _as_list(value: Any) -> list[str]:
    if value is None:
        return []
    if isinstance(value, str):
        return [_norm(value)]
    return [_norm(str(item)) for item in value]


def localization_all_gold(predicted: Sequence[str], gold: Sequence[str], k: int) -> bool:
    """True when every gold item appears in the top-k predictions (ties keep order)."""
    if not gold:
        return False
    top = [_norm(item) for item in predicted[:k]]
    return all(item in top for item in (_norm(g) for g in gold))


def precision_recall(predicted: Sequence[str], gold: Sequence[str]) -> tuple[float, float, float]:
    pred = {_norm(item) for item in predicted if _norm(item)}
    truth = {_norm(item) for item in gold if _norm(item)}
    if not pred and not truth:
        return 1.0, 1.0, 1.0
    if not pred:
        return 0.0, 0.0 if truth else 1.0, 0.0
    if not truth:
        return 0.0, 1.0, 0.0
    tp = len(pred & truth)
    precision = tp / len(pred)
    recall = tp / len(truth)
    if precision + recall == 0:
        return precision, recall, 0.0
    f1 = 2 * precision * recall / (precision + recall)
    return precision, recall, f1


def top_n_hit(predicted: Sequence[str], gold: Sequence[str], n: int) -> bool:
    truth = {_norm(item) for item in gold if _norm(item)}
    if not truth:
        return False
    top = {_norm(item) for item in predicted[:n]}
    return bool(top & truth)


def score_case(case: dict[str, Any]) -> dict[str, Any]:
    kind = case.get("kind")
    status = case.get("status", "AVAILABLE")
    if status == "UNAVAILABLE":
        return {"caseId": case.get("id"), "kind": kind, "status": "UNAVAILABLE", "score": None}
    predicted = _as_list(case.get("predicted"))
    gold = _as_list(case.get("gold"))
    if kind == "localization_file":
        hit = localization_all_gold(predicted, gold, 5)
        return {"caseId": case.get("id"), "kind": kind, "status": "SCORED", "score": 1.0 if hit else 0.0, "metric": "FileAcc@5"}
    if kind == "localization_function":
        hit = localization_all_gold(predicted, gold, 10)
        return {"caseId": case.get("id"), "kind": kind, "status": "SCORED", "score": 1.0 if hit else 0.0, "metric": "FunctionAcc@10"}
    counts = {"truePositives": len(set(predicted) & set(gold)), "predictedCount": len(set(predicted)), "goldCount": len(set(gold))}
    if kind == "impact":
        p, r, f1 = precision_recall(predicted, gold)
        return {"caseId": case.get("id"), "kind": kind, "status": "SCORED", "score": f1, "precision": p, "recall": r, "metric": "impact_f1", **counts}
    if kind == "rca":
        hit = top_n_hit(predicted, gold, 3)
        return {"caseId": case.get("id"), "kind": kind, "status": "SCORED", "score": 1.0 if hit else 0.0, "metric": "RCA_top3"}
    if kind == "review":
        p, r, f1 = precision_recall(predicted, gold)
        return {"caseId": case.get("id"), "kind": kind, "status": "SCORED", "score": f1, "precision": p, "recall": r, "metric": "review_f1", **counts}
    if kind == "qa":
        hit = top_n_hit(predicted, gold, 5)
        return {"caseId": case.get("id"), "kind": kind, "status": "SCORED", "score": 1.0 if hit else 0.0, "metric": "QA_top5"}
    raise ValueError(f"unsupported evaluation kind: {kind}")


def aggregate(set_name: str, results: Iterable[dict[str, Any]]) -> ScoreCard:
    rows = list(results)
    scored = [row for row in rows if row.get("status") == "SCORED"]
    unavailable = [row for row in rows if row.get("status") == "UNAVAILABLE"]
    metric = scored[0]["metric"] if scored else "none"
    value = None
    if scored:
        value = sum(float(row["score"]) for row in scored) / len(scored)
    details = {"results": rows}
    if scored and all("truePositives" in row for row in scored):
        tp, pred, gold = (sum(row[key] for row in scored) for key in ("truePositives", "predictedCount", "goldCount"))
        details.update(truePositives=tp, predictedCount=pred, goldCount=gold,
                       microPrecision=tp / pred if pred else None, microRecall=tp / gold if gold else None)
    return ScoreCard(
        set_name=set_name,
        cases=len(rows),
        scored=len(scored),
        unavailable=len(unavailable),
        metric=metric,
        value=value,
        details=details,
    )


def score_corpus(corpus: dict[str, Any]) -> dict[str, Any]:
    sets = corpus.get("sets") or {}
    cards = []
    for name, cases in sets.items():
        cards.append(aggregate(name, (score_case(case) for case in cases)).as_dict())
    return {
        "corpusId": corpus.get("id"),
        "version": corpus.get("version"),
        "cutoff": corpus.get("cutoff"),
        "sourcePolicy": corpus.get("sourcePolicy"),
        "sets": cards,
    }


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("corpus", type=Path, help="Path to versioned evaluation corpus JSON")
    parser.add_argument("--output", type=Path, help="Optional scorecard JSON output path")
    args = parser.parse_args(argv)
    corpus = json.loads(args.corpus.read_text(encoding="utf-8"))
    report = score_corpus(corpus)
    text = json.dumps(report, indent=2, sort_keys=True)
    if args.output:
        args.output.write_text(text + "\n", encoding="utf-8")
    print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())

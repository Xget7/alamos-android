#!/usr/bin/env python3
"""Read one Android run and its backend timings. Outputs contain timing metadata only."""
import argparse
from collections import Counter, defaultdict
from dataclasses import dataclass
from datetime import datetime
import json
import math
from pathlib import Path
import re


DECISION_PHASES = ("decision_capture", "decision_round_trip", "decision_recheck")
PATHS = {"/plan", "/plan/continue", "/check", "/execute-step"}
STAGES = {"route", "plan", "read_round", "final_check", "screen_decision", "screen_supervision"}
TOKEN = re.compile(r"[a-zA-Z0-9_:.\-/]{1,128}\Z")


@dataclass
class Span:
    step: int
    screen: str
    verb: str
    op: str
    outcome: str
    start: int
    end: int
    decision: str | None

    def ms(self):
        return round((self.end - self.start) / 1e6, 3)


def paired_android(lines, run):
    pairs = defaultdict(list)
    excluded = Counter()
    for line in lines:
        match = re.search(r"(?:\bAlamosPerf\s*:\s*|^)run=", line)
        if not match:
            continue
        fields = dict(re.findall(r"(\w+)=([^\s]+)", line[match.start():]))
        if fields.get("run") != run:
            continue
        try:
            screen, op, verb, outcome = (fields[k] for k in ("screen", "op", "verb", "outcome"))
            decision = fields.get("decision_id")
            if not all(TOKEN.fullmatch(v) for v in (screen, op, verb, outcome, decision or "-")):
                raise ValueError
            key = (int(fields["step"]), screen, verb, op, int(fields["attempt"]), decision)
            pairs[key].append((outcome, int(fields["at_ns"])))
        except (ValueError, KeyError):
            excluded["malformed"] += 1
    spans = []
    for (step, screen, verb, op, _, decision), events in pairs.items():
        starts = [t for state, t in events if state == "start"]
        ends = [(state, t) for state, t in events if state != "start"]
        if len(starts) != 1 or len(ends) != 1 or ends[0][1] < starts[0]:
            excluded["unpaired_or_duplicate"] += 1
            continue
        outcome, end = ends[0]
        if outcome in ("interrupted", "cancelled"):
            excluded[outcome] += 1
            continue
        spans.append(Span(step, screen, verb, op, outcome, starts[0], end, decision))
    return sorted(spans, key=lambda span: span.start), dict(excluded)


def active_ms(spans):
    """Union of measured intervals on the same clock."""
    end = -1
    total = 0
    for span in sorted(spans, key=lambda item: item.start):
        total += max(0, span.end - max(span.start, end))
        end = max(end, span.end)
    return round(total / 1e6, 3)


def backend_events(lines, ids):
    rows = defaultdict(list)
    for line in lines:
        try:
            item = json.loads(line)
        except ValueError:
            continue
        if not isinstance(item, dict):
            continue
        key = item.get("requestId")
        if not isinstance(key, str) or key not in ids:
            continue
        ms = item.get("durationMs")
        if type(ms) not in (int, float) or not math.isfinite(ms) or ms < 0:
            continue
        record = {"ms": ms}
        if item.get("event") == "request" and item.get("path") in PATHS:
            record["path"] = item["path"]
            if type(item.get("status")) == int:
                record["status"] = item["status"]
        elif item.get("event") == "stage" and item.get("stage") in STAGES:
            record["stage"] = item["stage"]
            for k in ("model", "outcome"):
                if isinstance(item.get(k), str) and TOKEN.fullmatch(item[k]):
                    record[k] = item[k]
            for k in ("inputTokens", "outputTokens", "cachedTokens"):
                if type(item.get(k)) == int and item[k] >= 0:
                    record[k] = item[k]
        else:
            continue
        rows[key].append((item.get("ts"), record))
    return rows


def server_window(records, end_paths=("/check",)):
    """Use backend receipt and completion boundaries from the same clock."""
    starts, ends = [], []
    for ts, row in records:
        if (row.get("path") != "/plan" and row.get("path") not in end_paths) or not isinstance(ts, str):
            continue
        try:
            instant = datetime.fromisoformat(ts.replace("Z", "+00:00"))
        except ValueError:
            continue
        if instant.tzinfo is None:
            continue
        epoch_ms = round(instant.timestamp() * 1000)
        if row["path"] == "/plan":
            starts.append(epoch_ms - row["ms"])
        if row["path"] in end_paths:
            ends.append(epoch_ms)
    if starts and ends and max(ends) >= min(starts):
        return round(max(ends) - min(starts), 3)
    return None


def report(android_lines, backend_lines, run):
    spans, excluded = paired_android(android_lines, run)
    attempts = [s for s in spans if s.op == "screen_decision" and s.decision]
    backend = backend_events(backend_lines, {run} | {s.decision for s in attempts})
    run_records = backend[run]
    step_spans = [s for s in spans if s.op == "step"]
    opened = [s for s in spans if s.op == "session_open" and s.outcome == "opened"]
    closed = [s for s in spans if s.op == "session" and s.outcome == "closed"]
    window = None
    if opened and Counter(s.screen for s in opened) == Counter(s.screen for s in closed):
        start, end = min(s.start for s in opened), max(s.end for s in closed)
        if end >= start:
            window = round((end - start) / 1e6, 3)
    baseline = min((s.start for s in opened or step_spans), default=0)
    steps = []
    for s in step_spans:
        operations = defaultdict(list)
        for nested in spans:
            if (nested.step, nested.screen) == (s.step, s.screen) and nested.op != "step":
                operations[nested.op].append(nested)
        steps.append({"step": s.step, "screen": s.screen, "verb": s.verb, "outcome": s.outcome,
                      "start_offset_ms": round((s.start - baseline) / 1e6, 3), "elapsed_ms": s.ms(),
                      "operations": {op: {"count": len(parts), "active_ms": active_ms(parts)}
                                     for op, parts in operations.items()}})
    decisions = []
    for s in attempts:
        subs = {part.op: part.ms() for part in spans if part.decision == s.decision and part.op in DECISION_PHASES}
        decisions.append({"id": s.decision, "step": s.step, "screen": s.screen, "outcome": s.outcome,
                          "android_ms": s.ms(), "android_phase_ms": subs,
                          "unobserved_phases": [op for op in DECISION_PHASES if op not in subs],
                          "backend": [row for _, row in backend[s.decision]]})
    missing = ["user input to first plan request", "final result presented to user"]
    if window is None:
        missing.append("matched Android session open and close boundaries")
    if not step_spans:
        missing.append("completed Android step spans")
    for path in ("/plan", "/check"):
        if not any(row.get("path") == path for _, row in run_records):
            missing.append("backend " + path)
    if any(not d["backend"] for d in decisions):
        missing.append("backend records for one or more decision IDs")
    return {"run": run, "android_session_window_ms": window,
            "android_steps_active_ms": active_ms(step_spans) if step_spans else None,
            "steps": steps, "decisions": decisions, "excluded_android_spans": excluded,
            "backend_run": [row for _, row in run_records],
            "backend_first_plan_to_last_plan_response_ms": server_window(run_records, ("/plan", "/plan/continue")),
            "backend_first_plan_to_last_check_ms": server_window(run_records),
            "unobserved": missing}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--android", type=Path, required=True)
    parser.add_argument("--backend", type=Path, required=True)
    parser.add_argument("--run", required=True)
    args = parser.parse_args()
    if not TOKEN.fullmatch(args.run):
        parser.error("invalid run identifier")
    with args.android.open(errors="replace") as android, args.backend.open(errors="replace") as backend:
        result = report(android, backend, args.run)
    print(json.dumps(result, indent=2))
    if not result["steps"] and not result["backend_run"]:
        raise SystemExit("No complete step or backend records for this run.")


if __name__ == "__main__":
    main()

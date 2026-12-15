#!/usr/bin/env python3
"""Join private Android journal events to model timings. Read a debug device with root adb."""
import argparse
import hashlib
import json
import shlex
import subprocess
from pathlib import Path

DB = "/data/user/0/app.alamos.agent/no_backup/journal.db"
FIELDS = ("ts", "stage", "model", "outcome", "durationMs", "inputTokens", "outputTokens",
          "cachedTokens", "reasoningTokens", "failure", "tried", "why", "proposedAction",
          "proposedNode", "goalKind", "priorResult", "planActions", "appSearch")


def traces(rows, records):
    runs = {}
    decisions = {}
    for record in records:
        if record.get("event") != "stage":
            continue
        key = record.get("taskHash") or record.get("requestId")
        decisions[key] = {field: record[field] for field in FIELDS if field in record}
    for row in rows:
        key = hashlib.sha256(row["run"].split("/")[-1].encode()).hexdigest()[:24]
        run = runs.setdefault(key, {"taskHash": key, "planner": decisions.get(key), "events": []})
        event = {k: row[k] for k in ("id", "at", "step", "kind")}
        detail = row["detail"]
        if detail.startswith("{"):
            data = json.loads(detail)
            for field in ("do", "repair", "class", "event", "nodes", "kind", "cause", "tried"):
                if field in data:
                    event["actionKind" if field == "kind" else field] = data[field]
            if isinstance(data.get("at"), int):
                event["node"] = data["at"]
            if "requestId" in data:
                event["modelDecision"] = decisions.get(data["requestId"])
        elif row["kind"] in ("after", "no_action"):
            event["result"] = detail
        if row["timing"]:
            event["timing"] = {k: v for k, v in json.loads(row["timing"]).items() if isinstance(v, int)}
        run["events"].append(event)
    return list(runs.values())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("service_log", type=Path)
    parser.add_argument("--runs", type=int, default=1, choices=range(1, 101), metavar="1..100")
    args = parser.parse_args()
    query = ("SELECT id,at,run,step,kind,detail,timing FROM steps WHERE run IN "
             f"(SELECT run FROM steps GROUP BY run ORDER BY max(id) DESC LIMIT {args.runs}) ORDER BY id")
    command = shlex.join(["sqlite3", "-readonly", "-json", DB, query])
    output = subprocess.check_output(["adb", "-s", args.serial, "shell", command], text=True)
    with args.service_log.open() as stream:
        def records():
            for line in stream:
                try:
                    record = json.loads(line)
                except json.JSONDecodeError:
                    continue
                if isinstance(record, dict):
                    yield record
        print(json.dumps(traces(json.loads(output or "[]"), records()), indent=2))


if __name__ == "__main__":
    main()

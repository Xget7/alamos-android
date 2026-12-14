import importlib.util
import json
from pathlib import Path
import sys
import unittest

path = Path(__file__).resolve().parents[2] / "run_performance.py"
spec = importlib.util.spec_from_file_location("run_performance", path)
perf = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = perf
spec.loader.exec_module(perf)


def event(step, screen, op, attempt, at, outcome, decision=None):
    suffix = " decision_id=" + decision if decision else ""
    return (f"AlamosPerf: run=run1 step={step} screen={screen} verb=TAP op={op} attempt={attempt} "
            f"at_ns={at * 1000000} outcome={outcome}" + suffix)


class ReportTest(unittest.TestCase):
    def test_lanes_overlap_and_unpaired_spans_do_not_count(self):
        events = [event(1, "a", "step", 1, 10, "start"), event(1, "a", "step", 1, 40, "done"),
                  event(2, "b", "step", 1, 20, "start"), event(2, "b", "step", 1, 80, "done"),
                  event(3, "b", "step", 1, 85, "done")]
        result = perf.report(events, [], "run1")
        self.assertEqual(result["android_steps_active_ms"], 70)
        self.assertEqual(result["excluded_android_spans"], {"unpaired_or_duplicate": 1})
        self.assertIsNone(result["android_session_window_ms"])
        self.assertIn("backend /check", result["unobserved"])

    def test_exact_decision_id_and_whitelisted_fields(self):
        events = [event(4, "a", op, i, time, outcome, "d1") for op, i in [
            ("screen_decision", 1), ("decision_round_trip", 2)]
            for time, outcome in [(10, "start"), (50, "done")]]
        server = [json.dumps({"event": "stage", "requestId": key, "stage": "screen_decision",
                              "durationMs": 17, "model": value, "prompt": "private text"})
                  for key, value in [("d1", "qwen"), ("d12", "wrong-model")]]
        result = perf.report(events, server, "run1")
        entry = result["decisions"][0]
        self.assertEqual(entry["android_phase_ms"], {"decision_round_trip": 40})
        self.assertEqual(entry["backend"], [{"stage": "screen_decision", "ms": 17, "model": "qwen"}])
        self.assertNotIn("private", json.dumps(result))

    def test_server_clock_bounds_include_gaps_and_skip_unrelated_routes(self):
        rows = [
            ("2026-11-29T20:00:02.000Z", {"path": "/plan", "ms": 1000}),
            ("2026-11-29T20:00:03.500Z", {"path": "/check", "ms": 200}),
        ]
        self.assertEqual(perf.server_window(rows), 2500)
        self.assertIsNone(perf.server_window(rows[:1]))


if __name__ == "__main__":
    unittest.main()

import importlib.util
import subprocess
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
SOURCES = ["FrameMarker.java", "LaneCheck.java", "FrameMarkerCheck.java"]
SPEC = importlib.util.spec_from_file_location("frame_capture", HERE / "test.py")
capture = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(capture)


def sample(lane, index, frame="fresh", display=None, code=-1):
    found = {"lane": lane, "index": index, "start_ns": 0, "callback_ns": 1_000, "completed_ns": 2_000, "code": code}
    if code == -1:
        found.update(checked_ns=1_500, frame=frame)
        if display is not None:
            found["display"] = display
    return found


class FrameMarkerTest(unittest.TestCase):
    def test_marker_rejects_stale_and_foreign_frames(self):
        with tempfile.TemporaryDirectory() as out:
            subprocess.run(["javac", "--release", "17", "-d", out, *(HERE / s for s in SOURCES)], check=True)
            result = subprocess.run(["java", "-cp", out, "app.alamos.capturebench.FrameMarkerCheck"],
                                    capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)

    def test_only_fresh_frames_from_one_separate_display_per_lane_count(self):
        good = [sample(0, 0, display=17), sample(0, 1, display=17), sample(1, 0, display=18), sample(1, 1, display=18)]
        self.assertEqual(4, capture.summarize(good)["success"])
        self.assertTrue(capture.separate_displays(good, 2))

        stale = good[:3] + [sample(1, 1, "stale", 18)]
        self.assertEqual(3, capture.summarize(stale)["success"])
        self.assertEqual({"fresh": 3, "stale": 1}, capture.summarize(stale)["frame_checks"])

        shared = [sample(0, 0, display=17), sample(1, 0, display=17)]
        self.assertFalse(capture.separate_displays(shared, 2))
        moved = [sample(0, 0, display=17), sample(0, 1, display=19)]
        self.assertFalse(capture.separate_displays(moved, 1))
        self.assertEqual(0, capture.summarize([sample(0, 0, code=4)])["success"])


if __name__ == "__main__":
    unittest.main()

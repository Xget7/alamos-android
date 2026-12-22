import importlib.util
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

BOARD_TOOL = Path(__file__).resolve().parents[1] / "board.py"
spec = importlib.util.spec_from_file_location("board", BOARD_TOOL)
board = importlib.util.module_from_spec(spec)
spec.loader.exec_module(board)

TICKET = """# 01: Sample ticket

Status: ready-for-agent
State: review
Queue: current
Milestone: m1
Owner: agent
Updated: 2026-12-09T00:00:00+00:00
Branch: sample
PR: https://github.com/Xget7/alamos-android/pull/7
Evidence: none
Resolution: none
Next action: review the change
Tags: tools

## Acceptance

- [ ] The sample works
"""


class PullUrlTest(unittest.TestCase):
    def test_https_remote(self):
        self.assertEqual(board.pull_url("https://github.com/someone/alamos.git\n"),
                         "https://github.com/someone/alamos/pull/")

    def test_https_remote_without_suffix(self):
        self.assertEqual(board.pull_url("https://github.com/someone/alamos"),
                         "https://github.com/someone/alamos/pull/")

    def test_scp_style_remote(self):
        self.assertEqual(board.pull_url("git@github.com:someone/alamos.git"),
                         "https://github.com/someone/alamos/pull/")

    def test_ssh_remote_with_port(self):
        self.assertEqual(board.pull_url("ssh://git@example.com:2222/team/alamos.git"),
                         "https://example.com/team/alamos/pull/")

    def test_local_path_remote_uses_the_fallback(self):
        self.assertEqual(board.pull_url("/srv/git/alamos.git"), board.FALLBACK_PULL_URL)

    def test_file_remote_uses_the_fallback(self):
        self.assertEqual(board.pull_url("file:///srv/git/alamos.git"), board.FALLBACK_PULL_URL)


class BoardCommandTest(unittest.TestCase):
    def setUp(self):
        self.repo = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.repo)
        (self.repo / "tools").mkdir()
        shutil.copy(BOARD_TOOL, self.repo / "tools/board.py")
        subprocess.run(["git", "init", "-q", str(self.repo)], check=True)

    def run_board(self, *args):
        return subprocess.run([sys.executable, "tools/board.py", *args], cwd=self.repo,
                              capture_output=True, text=True)

    def test_check_without_a_tracker_stops_with_a_clear_message(self):
        result = self.run_board("check")
        self.assertEqual(result.returncode, 1)
        self.assertNotIn("Traceback", result.stderr)
        self.assertIn(".scratch/alamos/issues does not exist", result.stderr)
        self.assertIn(board.TRACKER_GUIDE, result.stderr)
        self.assertFalse((self.repo / ".scratch").exists())

    def test_render_links_pull_requests_to_the_origin_remote(self):
        subprocess.run(["git", "-C", str(self.repo), "remote", "add", "origin",
                        "git@example.com:team/fork.git"], check=True)
        issues = self.repo / ".scratch/alamos/issues"
        issues.mkdir(parents=True)
        (issues / "01-sample.md").write_text(TICKET)
        result = self.run_board("render")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("[#7](https://example.com/team/fork/pull/7)", (self.repo / "BOARD.md").read_text())

    def test_render_without_an_origin_remote_uses_the_fallback(self):
        issues = self.repo / ".scratch/alamos/issues"
        issues.mkdir(parents=True)
        (issues / "01-sample.md").write_text(TICKET)
        result = self.run_board("render")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(f"[#7]({board.FALLBACK_PULL_URL}7)", (self.repo / "BOARD.md").read_text())


if __name__ == "__main__":
    unittest.main()

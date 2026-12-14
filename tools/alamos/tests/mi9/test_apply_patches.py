from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[2] / "builder" / "apply-patches.sh"
PROJECT = "packages/apps/Launcher3"


def git(tree, *args):
    return subprocess.run(["git", "-C", str(tree), *args], check=True, capture_output=True, text=True).stdout


def patch_from(tree, change):
    git(tree, "add", "-A")
    git(tree, "commit", "-qm", "base")
    change()
    diff = git(tree, "diff")
    git(tree, "checkout", "-q", "--", ".")
    return diff


class ApplyPatchesTest(unittest.TestCase):
    def setUp(self):
        self.work = Path(tempfile.mkdtemp())
        self.source = self.work / "source"
        self.tree = self.source / PROJECT
        self.tree.mkdir(parents=True)
        self.file = self.tree / "Taskbar.java"
        self.file.write_text("one\nbar\nthree\n")
        draft = self.work / "draft"
        draft.mkdir()
        git(draft, "init", "-q")
        git(draft, "config", "user.email", "test@example.invalid")
        git(draft, "config", "user.name", "test")
        (draft / "Taskbar.java").write_text("one\nbar\nthree\n")
        first = patch_from(draft, lambda: (draft / "Taskbar.java").write_text("one\nphone bar\nthree\n"))
        (draft / "Taskbar.java").write_text("one\nphone bar\nthree\n")
        second = patch_from(draft, lambda: (draft / "Taskbar.java").write_text("one\nphone bar switch\nthree\n"))
        self.roots = []
        for name, text in (("lineage-patches", first), ("shared-patches", second)):
            series = self.work / name / PROJECT.replace("/", "__")
            series.mkdir(parents=True)
            (series / (name + ".patch")).write_text(text)
            self.roots.append(str(self.work / name))

    def run_script(self):
        return subprocess.run(["bash", str(SCRIPT), str(self.source), *self.roots], capture_output=True, text=True)

    def test_second_run_sees_both_series_applied(self):
        self.assertEqual(self.run_script().returncode, 0)
        again = self.run_script()
        self.assertEqual(again.returncode, 0, again.stderr)
        self.assertEqual(again.stdout.count("Patch already applied"), 2)
        self.assertEqual(self.file.read_text(), "one\nphone bar switch\nthree\n")

    def test_applies_the_second_series_after_the_first(self):
        subprocess.run(["bash", str(SCRIPT), str(self.source), self.roots[0]], check=True, capture_output=True)
        result = self.run_script()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("Patch applied: " + PROJECT + "/shared-patches.patch", result.stdout)
        self.assertEqual(self.file.read_text(), "one\nphone bar switch\nthree\n")


if __name__ == "__main__":
    unittest.main()

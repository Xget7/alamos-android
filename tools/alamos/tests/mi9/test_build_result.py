import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest

path = Path(__file__).resolve().parents[2] / "builder" / "build_result.py"
spec = importlib.util.spec_from_file_location("build_result", path)
build_result = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = build_result
spec.loader.exec_module(build_result)


class BuildResult(unittest.TestCase):
    def test_a_finished_build_with_exit_code_0_ended_well(self):
        self.assertTrue(build_result.ended_well(json.dumps({"state": "finished", "exit_code": 0})))

    def test_a_build_unit_that_stopped_while_it_ran_did_not_end_well(self):
        self.assertFalse(build_result.ended_well(json.dumps({"pid": 1, "state": "running"})))

    def test_a_failed_or_stopped_build_did_not_end_well(self):
        self.assertFalse(build_result.ended_well(json.dumps({"state": "finished", "exit_code": 1})))
        self.assertFalse(build_result.ended_well(json.dumps({"state": "stopped", "exit_code": 0})))

    def test_a_record_that_is_not_readable_did_not_end_well(self):
        self.assertFalse(build_result.ended_well(""))
        self.assertFalse(build_result.ended_well("[]"))

    def test_the_command_reads_the_record_file(self):
        with tempfile.TemporaryDirectory() as folder:
            record = Path(folder) / "build.log.status.json"
            self.assertEqual(1, build_result.main(str(record)))
            record.write_text(json.dumps({"state": "running"}))
            self.assertEqual(1, build_result.main(str(record)))
            record.write_text(json.dumps({"state": "finished", "exit_code": 0}))
            self.assertEqual(0, build_result.main(str(record)))


if __name__ == "__main__":
    unittest.main()

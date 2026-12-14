#!/usr/bin/env python3
import copy
import json
import re
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import functions

FORMAT_SOURCE = functions.ROOT / "os/vendor/alamos/libs/appfunctions/src/app/alamos/functions/Format.java"
WORDS_SOURCE = functions.ROOT / "os/vendor/alamos/apps/AlamosAgent/src/app/alamos/agent/domain/command/Words.kt"
PARAM_SOURCE = functions.ROOT / "os/vendor/alamos/libs/appfunctions/src/app/alamos/functions/Param.java"
VALID = {
    "standard": 1,
    "functions": [
        {
            "id": "setAlarm",
            "class": "reversible",
            "does": "Adds an alarm to the Clock app and turns it on.",
            "params": [
                {"name": "time", "format": "time", "required": True, "does": "The time of the alarm."},
                {"name": "days", "format": "choice", "many": True, "choices": ["mon", "tue"], "does": "The days on which the alarm repeats."},
            ],
            "returns": "The alarm as JSON with id, time, days and on.",
        },
        {"id": "listAlarms", "class": "read", "does": "Lists the alarms of the Clock app.", "returns": "JSON with items and more."},
    ],
}
MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="p">
<application><service android:name=".F" android:exported="true" android:permission="{permission}">
<property android:name="android.app.appfunctions.v2" android:value="app_functions_v2.xml" />
<property android:name="android.app.appfunctions.schema" android:value="app_functions_schema.xsd" />
<intent-filter><action android:name="android.app.appfunctions.AppFunctionService" /></intent-filter>
</service></application></manifest>"""


def changed(path, value):
    definition = copy.deepcopy(VALID)
    target = definition
    for key in path[:-1]:
        target = target[key]
    target[path[-1]] = value
    return definition


class FunctionsTest(unittest.TestCase):
    def test_a_valid_definition_has_no_errors(self):
        self.assertEqual([], functions.validate(VALID))

    def test_each_broken_rule_gives_one_error_that_names_the_place(self):
        cases = [
            (["standard"], 2, "standard: must be 1"),
            (["functions", 0, "id"], "SetAlarm", "functions[0].id: must match"),
            (["functions", 1], VALID["functions"][0], "setAlarm: the id occurs two times"),
            (["functions", 0, "class"], "safe", "setAlarm.class: must be one of"),
            (["functions", 0, "class"], "read", "setAlarm.class: a read function starts with"),
            (["functions", 1, "class"], "reversible", "listAlarms.class: a read function starts with"),
            (["functions", 0, "id"], "deleteAlarm", "deleteAlarm.class: the id names an action that cannot be undone"),
            (["functions", 0, "id"], "bookAlarm", "bookAlarm.id: the id names an order or a payment"),
            (["functions", 0, "for"], "WhatsApp", "setAlarm.for: must be the package name"),
            (["functions", 0, "shows"], "yes", "setAlarm.shows: must be true or false"),
            (["functions", 0, "does"], "Adds an alarm", "setAlarm.does: write one sentence"),
            (["functions", 0, "returns"], "", "setAlarm.returns: write one sentence"),
            (["functions", 0, "params", 0, "format"], "clock", "setAlarm.time.format: must be one of"),
            (["functions", 0, "params", 0, "name"], "Time", "setAlarm.params: each name must match"),
            (["functions", 0, "params", 1, "name"], "time", "setAlarm.time: the name occurs two times"),
            (["functions", 0, "params", 1, "choices"], ["mon"], "setAlarm.days.choices: write 2 to 32"),
            (["functions", 0, "params", 0, "many"], True, "setAlarm.time: only a choice parameter"),
            (["functions", 0, "params", 0, "type"], "x", "setAlarm.time.type: unknown key"),
            (["functions", 0, "title"], "x", "setAlarm.title: unknown key"),
        ]
        for path, value, expected in cases:
            errors = functions.validate(changed(path, value))
            self.assertEqual(1, len(errors), (path, errors))
            self.assertTrue(errors[0].startswith(expected), errors[0])

    def test_the_metadata_carries_the_class_the_description_and_each_parameter(self):
        text = functions.metadata(VALID)
        for part in [
            "<functionId>setAlarm</functionId>",
            "<alamosStandard>1</alamosStandard>",
            "<alamosClass>reversible</alamosClass>",
            "<description>Adds an alarm to the Clock app and turns it on.</description>",
            "<id>setAlarm/parameters/time</id>",
            "<isRequired>true</isRequired>",
            "<description>The time of the alarm. Format: HH:MM on the 24-hour clock.</description>",
            "Format: one or more of the listed values, with a comma between them (mon,tue).",
            "<id>setAlarm/response/type</id>",
            "<alamosClass>read</alamosClass>",
        ]:
            self.assertIn(part, text)
        self.assertEqual(2, text.count("<appfunction>"))

    def test_a_function_for_another_app_names_it_in_the_metadata(self):
        text = functions.metadata(changed(["functions", 0, "for"], "com.whatsapp"))
        self.assertEqual(1, text.count("<alamosFor>com.whatsapp</alamosFor>"))
        self.assertNotIn("alamosFor", functions.metadata(VALID))

    def test_a_function_that_shows_its_app_says_so_in_the_metadata(self):
        text = functions.metadata(changed(["functions", 0, "shows"], True))
        self.assertEqual(1, text.count("<alamosShows>true</alamosShows>"))
        self.assertNotIn("alamosShows", functions.metadata(changed(["functions", 0, "shows"], False)))
        self.assertNotIn("alamosShows", functions.metadata(VALID))

    def test_the_schema_has_each_property_that_the_metadata_writes(self):
        schema = functions.SCHEMA_SOURCE.read_text(encoding="utf-8")
        text = functions.metadata(changed(["functions", 0, "shows"], True))
        text += functions.metadata(changed(["functions", 0, "for"], "com.whatsapp"))
        for name in sorted(set(re.findall(r"<(alamos[A-Za-z]+)>", text))):
            self.assertIn(f'<xs:element name="{name}" cardinality="2"', schema)

    def test_the_class_words_are_the_words_of_the_class_rule_of_the_agent(self):
        lists = re.findall(r'Words\(\s*((?:"[^"]*"[\s+]*)+),', WORDS_SOURCE.read_text(encoding="utf-8"))
        words = ["".join(re.findall(r'"([^"]*)"', part)).split("|") for part in lists]
        self.assertEqual([functions.ORDER_OR_PAY, functions.CANNOT_UNDO], words)

    def test_the_shapes_are_the_shapes_of_the_library(self):
        source = FORMAT_SOURCE.read_text(encoding="utf-8")
        shapes = dict(re.findall(r'^    [A-Z]+\("([a-z]+)", "([^"]+)"\)[,;]$', source, re.MULTILINE))
        self.assertEqual(functions.SHAPES, shapes)
        self.assertIn(f'"{functions.MANY_SHAPE}"', PARAM_SOURCE.read_text(encoding="utf-8"))

    def test_check_accepts_generated_files_and_refuses_stale_ones(self):
        with tempfile.TemporaryDirectory() as folder:
            assets = Path(folder)
            (assets / functions.DEFINITION).write_text(json.dumps(VALID), encoding="utf-8")
            self.assertEqual(2, len(functions.check(assets, None)))
            self.assertEqual([], functions.generate(assets))
            manifest = assets / "AndroidManifest.xml"
            manifest.write_text(MANIFEST.format(permission=functions.SERVICE_PERMISSION), encoding="utf-8")
            self.assertEqual([], functions.check(assets, manifest))
            manifest.write_text(MANIFEST.format(permission="none"), encoding="utf-8")
            self.assertEqual(1, len(functions.check(assets, manifest)))
            (assets / functions.DEFINITION).write_text(json.dumps(changed(["functions", 1, "does"], "Lists alarms.")), encoding="utf-8")
            self.assertEqual(1, len(functions.check(assets, None)))

    def test_the_phone_check_compares_the_published_metadata(self):
        document = {
            "functionId": ["listAlarms"], "description": ["Lists the alarms of the Clock app."],
            "alamosClass": ["read"], "alamosStandard": [1], "enabledByDefault": [True],
        }
        listing = {"p": [{"AppFunctionStaticMetadata-p": document}]}
        errors = functions.check_published(VALID, "p", listing)
        self.assertEqual(["setAlarm: the phone does not list the function"], errors)
        document["alamosClass"] = ["reversible"]
        self.assertIn("listAlarms.alamosClass", functions.check_published(VALID, "p", listing)[1])

    def test_the_phone_check_compares_the_shows_property(self):
        shown = {"standard": 1, "functions": [VALID["functions"][1] | {"shows": True}]}
        document = {
            "functionId": ["listAlarms"], "description": ["Lists the alarms of the Clock app."],
            "alamosClass": ["read"], "alamosStandard": [1], "enabledByDefault": [True],
        }
        listing = {"p": [{"AppFunctionStaticMetadata-p": document}]}
        self.assertIn("listAlarms.alamosShows", functions.check_published(shown, "p", listing)[0])
        document["alamosShows"] = [True]
        self.assertEqual([], functions.check_published(shown, "p", listing))


if __name__ == "__main__":
    unittest.main()

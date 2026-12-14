#!/usr/bin/env python3
import argparse
import json
import re
import shutil
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from xml.sax.saxutils import escape

ROOT = Path(__file__).resolve().parents[3]
SCHEMA_SOURCE = ROOT / "os/vendor/alamos/libs/appfunctions/schema/app_functions_schema.xsd"
DEFINITION = "alamos_functions.json"
METADATA = "app_functions_v2.xml"
SCHEMA = "app_functions_schema.xsd"
STANDARD = 1
STRING_TYPE = 8
MAX_FUNCTIONS = 50
MAX_PARAMS = 16
MAX_DOES = 200
MAX_CHOICES = 32
CLASSES = ("read", "reversible", "irreversible")
READ_VERBS = ("get", "list", "find")
CANNOT_UNDO = (
    "send|delete|remove|erase|reset|uninstall|post|publish|submit|forward|reply|empty|discard|call|videocall|"
    "enviar|borrar|eliminar|publicar|responder|reenviar|desinstalar|vaciar|descartar|llamar|llamada|videollamada"
).split("|")
ORDER_OR_PAY = (
    "request|order|pay|buy|purchase|checkout|subscribe|book|reserve|confirm|choose|"
    "pedir|pagar|solicitar|comprar|abonar|reservar|confirmar|elegir|elige"
).split("|")
SHAPES = {
    "text": "text of 1 to 2000 characters",
    "int": "a whole number",
    "bool": "true or false",
    "time": "HH:MM on the 24-hour clock",
    "date": "YYYY-MM-DD",
    "datetime": "YYYY-MM-DDTHH:MM in the time zone of the phone",
    "phone": "a phone number",
    "id": "an id that a function of this app returned",
    "choice": "one of the listed values",
}
MANY_SHAPE = "one or more of the listed values, with a comma between them"
FUNCTION_ID = re.compile(r"[a-z][a-zA-Z0-9]{2,63}")
PARAM_NAME = re.compile(r"[a-z][a-zA-Z0-9_]{0,63}")
CHOICE = re.compile(r"[a-z0-9_]{1,32}")
PACKAGE = re.compile(r"[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+")
WORD = re.compile(r"[A-Z]?[a-z0-9]+")
ANDROID = "{http://schemas.android.com/apk/res/android}"
SERVICE_PERMISSION = "android.permission.BIND_APP_FUNCTION_SERVICE"
SERVICE_ACTION = "android.app.appfunctions.AppFunctionService"
PROPERTIES = {"android.app.appfunctions.v2": METADATA, "android.app.appfunctions.schema": SCHEMA}
FUNCTION_KEYS = {"id", "class", "for", "shows", "does", "params", "returns"}
PARAM_KEYS = {"name", "format", "required", "does", "choices", "many"}


def sentence(value, where, errors):
    if not isinstance(value, str) or not value.strip() or len(value) > MAX_DOES or not value.endswith("."):
        errors.append(f"{where}: write one sentence of at most {MAX_DOES} characters that ends with a period")


def words(identifier):
    return [word.lower() for word in WORD.findall(identifier)]


def validate(definition):
    errors = []
    if not isinstance(definition, dict) or definition.get("standard") != STANDARD:
        return [f"standard: must be {STANDARD}"]
    functions = definition.get("functions")
    if not isinstance(functions, list) or not 1 <= len(functions) <= MAX_FUNCTIONS:
        return [f"functions: write 1 to {MAX_FUNCTIONS} functions"]
    seen = set()
    for index, function in enumerate(functions):
        where = f"functions[{index}]"
        if not isinstance(function, dict):
            errors.append(f"{where}: must be an object")
            continue
        identifier = function.get("id")
        if not isinstance(identifier, str) or not FUNCTION_ID.fullmatch(identifier):
            errors.append(f"{where}.id: must match {FUNCTION_ID.pattern}")
            continue
        where = identifier
        if identifier in seen:
            errors.append(f"{where}: the id occurs two times")
        seen.add(identifier)
        for key in function.keys() - FUNCTION_KEYS:
            errors.append(f"{where}.{key}: unknown key")
        step_class = function.get("class")
        named = words(identifier)
        if any(word in ORDER_OR_PAY for word in named):
            errors.append(f"{where}.id: the id names an order or a payment, and no function orders or pays")
        elif step_class not in CLASSES:
            errors.append(f"{where}.class: must be one of {', '.join(CLASSES)}")
        elif any(word in CANNOT_UNDO for word in named) and step_class != "irreversible":
            errors.append(f"{where}.class: the id names an action that cannot be undone, so the class is irreversible")
        elif (named[0] in READ_VERBS) != (step_class == "read"):
            errors.append(f"{where}.class: a read function starts with {', '.join(READ_VERBS)}, and no other function does")
        target = function.get("for")
        if target is not None and not (isinstance(target, str) and PACKAGE.fullmatch(target)):
            errors.append(f"{where}.for: must be the package name of the app on which the function acts")
        if not isinstance(function.get("shows", False), bool):
            errors.append(f"{where}.shows: must be true or false; true when the user uses the app on the main screen after the call")
        sentence(function.get("does"), f"{where}.does", errors)
        sentence(function.get("returns"), f"{where}.returns", errors)
        params = function.get("params", [])
        if not isinstance(params, list) or len(params) > MAX_PARAMS:
            errors.append(f"{where}.params: write at most {MAX_PARAMS} parameters")
            continue
        names = set()
        for param in params:
            name = param.get("name") if isinstance(param, dict) else None
            if not isinstance(name, str) or not PARAM_NAME.fullmatch(name):
                errors.append(f"{where}.params: each name must match {PARAM_NAME.pattern}")
                continue
            at = f"{where}.{name}"
            if name in names:
                errors.append(f"{at}: the name occurs two times")
            names.add(name)
            for key in param.keys() - PARAM_KEYS:
                errors.append(f"{at}.{key}: unknown key")
            if param.get("format") not in SHAPES:
                errors.append(f"{at}.format: must be one of {', '.join(SHAPES)}")
            if not isinstance(param.get("required", False), bool) or not isinstance(param.get("many", False), bool):
                errors.append(f"{at}: required and many are true or false")
            sentence(param.get("does"), f"{at}.does", errors)
            choices = param.get("choices")
            if param.get("format") == "choice":
                valid = isinstance(choices, list) and 2 <= len(choices) <= MAX_CHOICES and len(set(choices)) == len(choices)
                if not valid or not all(isinstance(choice, str) and CHOICE.fullmatch(choice) for choice in choices):
                    errors.append(f"{at}.choices: write 2 to {MAX_CHOICES} different values that match {CHOICE.pattern}")
            elif choices is not None or param.get("many"):
                errors.append(f"{at}: only a choice parameter has choices and many")
    return errors


def shape(param):
    if param["format"] != "choice":
        return SHAPES[param["format"]]
    lead = MANY_SHAPE if param.get("many") else SHAPES["choice"]
    return f"{lead} ({','.join(param['choices'])})"


def tag(name, value, depth):
    return f"{'    ' * depth}<{name}>{escape(str(value))}</{name}>"


def string_type(name, identifier, nullable, depth):
    pad = "    " * depth
    return [
        f"{pad}<{name}>",
        tag("id", identifier, depth + 1),
        tag("type", STRING_TYPE, depth + 1),
        tag("isNullable", str(nullable).lower(), depth + 1),
        f"{pad}</{name}>",
    ]


def metadata(definition):
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<appfunctions>"]
    for function in definition["functions"]:
        identifier = function["id"]
        lines += [
            "    <appfunction>",
            tag("id", identifier, 2),
            tag("functionId", identifier, 2),
            tag("enabledByDefault", "true", 2),
            tag("alamosStandard", STANDARD, 2),
            tag("alamosClass", function["class"], 2),
            *([tag("alamosFor", function["for"], 2)] if "for" in function else []),
            *([tag("alamosShows", "true", 2)] if function.get("shows") else []),
            tag("description", function["does"], 2),
        ]
        for param in function.get("params", []):
            path = f"{identifier}/parameters/{param['name']}"
            required = param.get("required", False)
            lines += [
                "        <parameters>",
                tag("id", path, 3),
                tag("name", param["name"], 3),
                tag("isRequired", str(required).lower(), 3),
                tag("description", f"{param['does']} Format: {shape(param)}.", 3),
                *string_type("dataTypeMetadata", f"{path}/type", not required, 3),
                "        </parameters>",
            ]
        lines += [
            "        <response>",
            tag("id", f"{identifier}/response", 3),
            tag("isNullable", "false", 3),
            tag("description", function["returns"], 3),
            *string_type("valueType", f"{identifier}/response/type", False, 3),
            "        </response>",
            "    </appfunction>",
        ]
    return "\n".join(lines + ["</appfunctions>", ""])


def load(assets):
    path = Path(assets) / DEFINITION
    try:
        definition = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        return None, [f"{path}: {error}"]
    return definition, validate(definition)


def generate(assets):
    definition, errors = load(assets)
    if errors:
        return errors
    (Path(assets) / METADATA).write_text(metadata(definition), encoding="utf-8")
    shutil.copyfile(SCHEMA_SOURCE, Path(assets) / SCHEMA)
    return []


def check_manifest(manifest):
    try:
        root = ET.parse(manifest).getroot()
    except (OSError, ET.ParseError) as error:
        return [f"{manifest}: {error}"]
    for service in root.iter("service"):
        actions = {action.get(f"{ANDROID}name") for action in service.iter("action")}
        if SERVICE_ACTION not in actions:
            continue
        errors = []
        if service.get(f"{ANDROID}permission") != SERVICE_PERMISSION:
            errors.append(f"{manifest}: the service needs android:permission {SERVICE_PERMISSION}")
        if service.get(f"{ANDROID}exported") != "true":
            errors.append(f"{manifest}: the service needs android:exported true")
        declared = {item.get(f"{ANDROID}name"): item.get(f"{ANDROID}value") for item in service.iter("property")}
        for name, value in PROPERTIES.items():
            if declared.get(name) != value:
                errors.append(f"{manifest}: the service needs the property {name} with the value {value}")
        return errors
    return [f"{manifest}: no service has the action {SERVICE_ACTION}"]


def check(assets, manifest):
    definition, errors = load(assets)
    if errors:
        return errors
    generated = Path(assets) / METADATA
    if not generated.is_file() or generated.read_text(encoding="utf-8") != metadata(definition):
        errors.append(f"{generated}: not up to date; run functions.py generate")
    schema = Path(assets) / SCHEMA
    if not schema.is_file() or schema.read_bytes() != SCHEMA_SOURCE.read_bytes():
        errors.append(f"{schema}: not up to date; run functions.py generate")
    return errors + (check_manifest(manifest) if manifest else [])


def first(document, key):
    value = document.get(key)
    return value[0] if isinstance(value, list) and value else None


def check_published(definition, package, listing):
    published = {}
    for entry in listing.get(package, []):
        for key, document in entry.items():
            if key.startswith("AppFunctionStaticMetadata"):
                published[first(document, "functionId")] = document
    errors = []
    for function in definition["functions"]:
        identifier = function["id"]
        document = published.get(identifier)
        if document is None:
            errors.append(f"{identifier}: the phone does not list the function")
            continue
        expected = {
            "description": function["does"], "alamosClass": function["class"], "alamosStandard": STANDARD,
            "alamosFor": function.get("for"), "alamosShows": True if function.get("shows") else None,
            "enabledByDefault": True,
        }
        for key, value in expected.items():
            if first(document, key) != value:
                errors.append(f"{identifier}.{key}: the phone has {first(document, key)!r}, the definition has {value!r}")
        names = [first(param, "name") for param in document.get("parameters", [])]
        if names != [param["name"] for param in function.get("params", [])]:
            errors.append(f"{identifier}.parameters: the phone has {names}")
    return errors


def phone(assets, serial, package):
    definition, errors = load(assets)
    if errors:
        return errors
    command = ["adb", "-s", serial, "shell", "cmd", "app_function", "list-app-functions", "--package", package]
    listed = subprocess.run(command, capture_output=True, text=True, check=False)
    try:
        listing = json.loads(listed.stdout)
    except ValueError:
        return [f"The phone gave no function list: {listed.stdout.strip() or listed.stderr.strip()}"]
    return check_published(definition, package, listing)


def main():
    parser = argparse.ArgumentParser()
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("generate").add_argument("assets")
    checker = commands.add_parser("check")
    checker.add_argument("assets")
    checker.add_argument("--manifest")
    on_phone = commands.add_parser("phone")
    on_phone.add_argument("assets")
    on_phone.add_argument("serial")
    on_phone.add_argument("package")
    args = parser.parse_args()
    if args.command == "generate":
        errors = generate(args.assets)
    elif args.command == "check":
        errors = check(args.assets, args.manifest)
    else:
        errors = phone(args.assets, args.serial, args.package)
    for error in errors:
        print(error, file=sys.stderr)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())

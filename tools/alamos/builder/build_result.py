#!/usr/bin/env python3
import json
import sys

FINISHED = "finished"


def ended_well(record):
    try:
        status = json.loads(record)
    except ValueError:
        return False
    return isinstance(status, dict) and status.get("state") == FINISHED and status.get("exit_code") == 0


def main(path):
    try:
        with open(path) as handle:
            record = handle.read()
    except OSError:
        record = ""
    return 0 if ended_well(record) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))

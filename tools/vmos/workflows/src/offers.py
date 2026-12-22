"""Assemble the shared offer guard once for standalone and embedded cards."""
import json
from pathlib import Path

SRC = Path(__file__).resolve().parent / "offer"


def body(action):
    patterns = json.loads((SRC / "patterns.json").read_text())
    scan = (SRC / "scan.awk").read_text()
    for name in ("mask", "ref", "blue"):
        scan = scan.replace("@" + name.upper() + "@", patterns[name])
    text = (SRC / "check.sh").read_text()
    text = text.replace("@OWNER@", (SRC / "owner.sh").read_text()).replace("@SCAN@", scan)
    if action:
        text = text.split('finish "CHECK_ONLY', 1)[0] + (SRC / "action.sh").read_text()
    return text


def standalone(action):
    doc = json.loads((SRC / "card.json").read_text())
    cmd, log = doc["contents"]
    label = "DismissOffer v3 " + ("Action" if action else "Check")
    cmd["config"].update(description=label, content=body(action))
    log["config"]["message"] = "WOS " + label + " ${localOutcome}"
    return doc

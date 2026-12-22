"""Public calibration contains cropped control samples, never phone screens."""
from pathlib import Path
import json

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "src"


def calibration(key):
    return json.loads((SRC / "calibration" / (key + ".json")).read_text())


HUD = calibration("common")
QUEUES = HUD | calibration("T10Clock")
CLOCK_JS = (SRC / "deadlines.js").read_text() + "\n" + (SRC / "sidebar.js").read_text() + "\n"

scripts = {
    "T10Clock": (QUEUES, 150, CLOCK_JS),
    "T10": (QUEUES | calibration("T10"), 240, CLOCK_JS),
    "CityTimers": (HUD | calibration("CityTimers"), 155),
    "CityIncome": (HUD | calibration("CityIncome"), 165),
    "GatherMeat": (HUD | calibration("GatherMeat"), 185),
    "Daily": (HUD | calibration("Daily"), 165),
    "Trek": (HUD | calibration("Trek"), 155),
    "Intel": (HUD | calibration("Intel"), 170),
    "PetCheck": (HUD | calibration("PetCheck"), 175),
}

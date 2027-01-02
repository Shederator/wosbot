# Stamina HUD

On the supported 720 × 1280 City and World views, the can and current stamina
value share the HUD region `(8,101)` to `(105,126)`. Tapping that region opens
the existing Obtain more dialog; stamina is read from its fraction region, not
from the profile screen.

After five rejected OCR attempts, Frostguard captures the current dialog frame
as `logs/snapshot/stamina/<utc>-ocr-failed.png` before one Android Back returns
to City or World. The global diagnostic-snapshot setting still controls this:
when it is off, the warning records `snapshot=disabled` and no frame is kept.
The snapshot store validates PNG conversion, retains the newest 20 stamina
captures, and captures the desktop only when its separate global setting is on.

## Obtain more dialog

The fraction stands at the same height on every saved frame. The stamina item
does not: each extra row above it, such as the Storehouse supply or the pet
skill, moves it down by 142 px. Frostguard checks the first four rows for the
can icon with a green button, and reads the count from that same row. The gem
offer shows the same can with an orange button and moves into the item's place
when none are left, so the icon alone never allows a tap. The row must stand
still on two checks, because the dialog grows while it opens. Without an item
row the top-up ends as `UI_NOT_FOUND` and nothing is tapped.

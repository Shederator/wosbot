# Startup blockers

Initialization distinguishes startup blockers before attempting recovery:

- The resource-pack dialog has separate orange `Enter Game` and blue
  `Download Now` actions. Frostguard selects `Download Now` and waits up to ten
  minutes for a home/world postcondition so tasks do not run with missing
  assets.
- The English in-game `Welcome back` modal that can follow launch or resource
  download is dismissed at most once, and only when its title and concrete
  `Confirm` action both match in one fresh frame.
- Closeable promotional overlays are dismissed at most three times per
  initialization, and only when their concrete top-right close control matches
  inside the measured area `(540, 20)`–`(719, 280)`. Offer text, artwork, price, and currency are
  not used as evidence. Frostguard taps the matched control rather than sending
  a generic Back action.
- An English Trek result overlay is dismissed at most three times only after OCR
  of the lower `(0, 1160)`–`(719, 1279)` band normalizes to ordered whole words
  `tap` then `exit`; `anywhere` is optional. Frostguard taps the lower-centre
  hint area and waits for a fresh home/world frame, so the tap itself never
  records initialization success.
- The mandatory app-update dialog is identified pattern-first from both its
  stable `Update` title and the concrete `Update` action, with the one-action
  pale-blue panel used as supporting layout evidence. Frostguard taps only the
  matched button area, then evaluates fresh frames for up to ten minutes.
- A home/world postcondition or the separate resource-download prompt continues
  automatically without an incident. An unknown follow-up receives no input;
  it yields the profile for fifteen minutes and follows the persistent generic
  failure budget rather than claiming that store authentication is required.
- A post-click Google Play redirect is operator-owned in this scope. Frostguard
  requires foreground package `com.android.vending` after capturing a fresh
  post-click frame, independently of Store language or subpage. It creates one deduplicated
  `ACTION REQUIRED` incident, sends no Store input, stops the blocked game
  process, releases the emulator slot, and retries after one hour. Merely seeing
  the original in-game update dialog is not enough to create an incident.
- An unknown blocker first receives ten passive checks. If Whiteout Survival
  still owns the Android foreground window, Frostguard sends Android Back once
  and then reuses only verified startup handlers while requiring a fresh
  home/world postcondition. This covers stacked game-owned event and promotional
  overlays without depending on every rotating close icon. If the game is not
  foreground or home/world remains unavailable, no further input is sent. The
  profile-wide cooldown stops only the game,
  releases the slot for fifteen minutes, and never cycles the emulator or
  immediately retries Initialize.
- Emulator startup is bounded by at most three launch attempts with a 10-second
  poll delay. If the emulator fails to report running within this bound,
  `InitializeRoutine` captures an optional terminal diagnostic snapshot, logs
  the exhaustion, and enters a 15-minute profile cooldown
  (`startup.emulator-launch-timeout`) with `ActionRequiredContext`, releasing the
  emulator slot lease and stopping launch lock re-acquisition.
- A launch the backend rejects outright, such as a MuMu index that does not
  exist (`player index not found`), counts as a failed attempt and reaches the
  same cooldown. Before this, the rejection escaped as an unexpected error, kept
  the slot and retried every five minutes (live, 2026-12-05).

The generic `CloseCrossDetector` handles close controls in initialization,
restricted to the measured `(540, 20)`–`(719, 280)` area. A full upper-right
quarter produced a false match on the Welcome back dialog in saved-frame tests,
so initialization uses the detector's custom-area overload. It runs only after reconnect,
resource-download, Welcome-back, and mandatory-update classification,
preserving those higher-priority flows. Its three masked grayscale templates are covered by the
redacted startup frame
`modules/tasks/src/test/resources/startup/closeable-offer-overlay-20260821.png`.
The 10 October 2026 Craftsman's Treasure frame placed its white X around
`(637, 202)`–`(691, 256)`: the previous bounds clipped it, and the original
template did not represent its blue-canopy style. The revised bounded region and
second template are verified against a tightly cropped, reviewed fixture. Its
center must remain at or above y=240, which excludes the lower Welcome back
decoration exposed by the larger rectangle.

The reviewed Default-profile Myriad Bazaar frame from 17 October 2026 contains
no profile identifier and is retained as
`modules/tasks/src/test/resources/startup/myriad-bazaar-overlay-20261017.png`.
Its close control is centred around `(680, 43)`, so the former `y=65` boundary
excluded it. Initialization deliberately treats it as a generic closeable
overlay: in startup, the detected close control is sufficient evidence to tap,
regardless of the event or promotion behind it. The normal startup, post-update,
resource-download, and bounded Back-recovery paths all reuse this handler. The
log records the close score and dismissal count, and the caller waits for a
fresh home/world postcondition before success is possible. Existing offer and
Craftsman's Treasure controls remain covered, and the mandatory update, resource
download, Welcome back, and Android launcher fixtures remain non-closeable
negatives.

The measured mandatory-update title and button templates are
`mandatoryUpdateTitle.png` and `mandatoryUpdateButton.png`, cropped from the
real regression frame
`modules/tasks/src/test/resources/startup/mandatory-update-dialog-20260820.png`.
The current fix deliberately contains no Store-language OCR, Store button
template, localized Store full-frame fixture, or Store-subpage geometry. The
sign-in, app-detail, and Play Pass variants are retained only as external issue
evidence for future Store automation. The existing resource-download fixture
and flow remain separate.

A terminal blocker saves one PNG under `logs/snapshot/initialize/` before the
game process is stopped. The filename is a UTC timestamp and a type such as
`initialize-blocked`, `play-store-redirect`, `resource-download-timeout`, or
`update-follow-up`.
The terminal log line and copied incident diagnostics both carry the
workspace-relative path. The saved frame is the last decision frame, or one
fresh capture marked best-effort when that frame is missing. Passive checks
and startup states that recover do not save a frame. The shared store keeps
the 20 newest captures of each activity, so an Initialize capture is not
deleted when another task such as Bear saves one, and the reverse is also true.
When the global setting `DESKTOP_SNAPSHOT_ENABLED_BOOL` is on, the same event
also saves one desktop image under activity `desktop` and the same type.
The checkbox is off by default. Windows and X11 use `Robot` across every
attached screen. Wayland asks the session-bus screenshot portal with
`interactive` false and does not fall back to `Robot`. macOS uses the `Robot`
path and is not tested. A failed desktop capture does not cancel the emulator
frame or the cooldown.
These PNGs stay on disk unredacted and are never uploaded. Before sharing
one, review it and run the privacy redactor from `tools/privacy-redactor`
when that tool covers the visible text.

`ProfileCooldownException` is reusable by other tasks after their own bounded
recovery is exhausted. A supplied action-required context escalates
immediately; a context-free cooldown contributes to the generic persistent
failure budget. The queue keeps the requested next run, force-stops only the
game process, releases the emulator slot, and reacquires it before resuming. If
slot release fails, it retains lease ownership instead of acquiring a second
slot.

When a character identity is configured, Initialize reads it from Chief Profile
after verifying the Settings control. A configured ID takes precedence over a
name. Name-only profiles use a full-name comparison that removes an explicit
three-character bracketed alliance tag and preserves punctuation. It tolerates
only OCR noise: spacing, a trailing symbol-only token (such as `[ABC]Nimbus _`), and
one misread letter or digit in names of six or more characters. Extra or missing
characters never match, so `Snow` is not `Snowfall` and `Nimbus` is not
`Nimbus2`. Unreadable
identity blocks Initialize. A verified mismatch can launch name-based roster
selection, after which Initialize requires a fresh identity read. A failed
selection or identity check saves a best-effort startup snapshot and puts the
profile on a fifteen-minute cooldown. The retry preserves completion history,
and queued routines wait for Initialize to pass before resuming.

The sections under the Chief Profile card (Gift Showcase, Collection Gallery)
push it up, so the ID and name rows sit at different heights on different
accounts. The copy button beside the ID locates both rows. Without a match the
usual positions are read, and the exact identity comparison still decides.
Evidence: the redacted `profile/chief-profile-card-*-redacted.png` frames, at
720x1280. Heights other than these three are unverified.

Opening Chief Profile can show a `You're getting popular!` like notice that
hides Settings and the identity fields. Whenever Chief Profile is opened (for
the identity check, the post-switch check, or the switch itself) and Settings is
missing, close the notice with its `Amazing!` button, but only when the title and
the button are both visible, then require Settings again. Evidence: redacted
`profile/popularity-popup-over-profile.png` and
`profile/popularity-popup-group-over-profile.png` (2026-12-05 live blocks).

Offers such as Craftsman's Treasure can open a second or two after the city
first renders. On 2026-12-05 one opened 4 ms after `Home screen found`, so the
avatar tap did not open Chief Profile and the identity was unknown. Initialize
therefore waits three seconds after the first home match and runs the full
home-screen wait again, so the normal startup handlers (close cross, Welcome
back, one bounded Back) deal with late popups before the character check. The
identity check after a character switch uses the same settled wait, because the
reload shows the same late offers (live, 2026-12-05). An offer can still open
after the settle wait (about ten seconds into a reload), so an unreadable
identity gets one recovery through the same startup handlers and one more
read. Only then does it cause the cooldown. A match or a mismatch is never
retried.
Evidence: `startup/craftsman-treasure-after-home-20261205.png`.

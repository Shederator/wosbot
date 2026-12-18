# Task Design Guidelines

These guidelines apply when creating or changing Frostguard automation,
navigation, OCR, template, pixel, color, or timing behavior. Routines should be
readable, bounded, observable, and conservative with UI interaction.

## Documentation And Comments

Document only behavior that is difficult to infer from the code: game mechanics,
screen-state variants, safety constraints, fallback rationale, known unsupported
states, and real-frame evidence. Keep notes under `docs/task/` concise and update
them when those assumptions change. Do not duplicate method-level control flow
or keep improvement backlogs there.

Tests preserve executable behavior. Comments preserve a non-obvious reason next
to the affected logic. Explain measured UI, OCR, pattern, color, timing, or game
mechanic assumptions; do not narrate statements or add author/date history.

## Code Structure

Use named constants for meaningful coordinates, regions, delays, thresholds,
retry limits, and execution windows. Keep `execute()` at the algorithm level and
move details into intent-named helpers. Share reusable vision primitives through
`modules/vision` and reusable game interactions through `modules/automation`.

## Detection Strategy

Choose the signal based on what must be proven:

1. Template matching for stable icons, buttons, and visual identity.
2. Color or pixel matching for state such as enabled, selected, or warning.
3. OCR for text, numbers, timers, costs, and labels.

No signal is perfect. Templates can fail because of scale, crops, weather, or
animation; OCR can misread icons, small text, and wrong regions; colors usually
prove state rather than identity. Combine evidence for risky actions and measure
regions, thresholds, and template sizes against real frames instead of guessing.

## Detection And Interaction

Prefer detected targets over fixed coordinates. When a template result includes
its point and size, tap within that detected area. Use named fixed regions only
when no reliable detected target exists, and document the reason when the choice
is fragile.

Use `tapRandomPoint(...)` for bounded areas. Allow realistic settle time after
navigation, tab changes, dialogs, battles, and rewards. Avoid rapid repeated taps
while waiting for a state change. Pass detected state into action methods rather
than immediately detecting the same state again.

## Bounded And Safe Execution

Capture speed differs by backend, so an attempt count alone is not a duration.
`TemplateSearchHelper` and `ResilientOcrExecutor` pace their retries through
`RetryPacing`; use them, or `RetryPacing` directly, instead of a hand-written
capture loop. When a screen can take longer to load, also set a minimum duration
such as `withMinSearchMillis`.

Every loop needs a timeout, retry limit, or explicit state transition. Expected
exit paths must reschedule or intentionally stop. Centralize scheduling decisions
when practical to avoid hidden double-rescheduling, and verify important actions
before continuing when a reliable success signal exists.

An unconfirmed tap, a missing read, or an unreadable screen is an unknown
outcome. Do not record completion, a purchase, a claim, progress, or a resource
spend for it, and do not log that run as completed. Retry an unknown outcome on
a short bounded delay. Do not schedule the next daily or weekly reset for it,
and do not leave a recurring task's schedule unchanged: an unchanged schedule
runs again immediately. Schedule a reset only after positive evidence that the
action landed, the offer or attempt is actually exhausted, or the required
control is absent for a reason the task already treats as finished.

When data or a required control should have been visible and was not, save one
diagnostic snapshot and log one precise line: what was expected, what was
observed, the next run time, and the snapshot path. Do not add that line to a
success path or to a hot retry loop. Retain a frame the image converter can
decode. A screencap stores color depth in bits per pixel, so
RawImageData.isValid() does not decide retention.

Scheduler and profile-switching behavior must leave enough time for screens and
emulator state to stabilize. Avoid aggressive back-to-back work after profile
load unless the task is explicitly time-sensitive. Unknown states should exit
conservatively rather than create implicit loops. A capture or OCR failure that
is an ADB, stop, preemption, cooldown, or reconnect signal must propagate.
Swallowing it as a domain retry hides the connection failure.

## Logging And Statistics

Log important state transitions, decisions, evidence, fallback reasons, and the
next scheduling outcome. Name an unknown outcome as unknown, and name a
validated timer or completed action only when the evidence passed. Use debug or
trace for failed intermediate attempts in a retry chain that later succeeds.
Avoid noisy logs in hot loops and do not emit high-level incidents for
recovered retries.

Update statistics only for meaningful outcomes such as fights won or lost,
items claimed, purchases made, or refreshes used.

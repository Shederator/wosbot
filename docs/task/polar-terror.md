# Polar Terror Reward Details

The supported 720x1280 Reward Details dialog has two layouts. Without Expert Bonus, `Special Rewards
(N left)` is initially at `(35,510)`–`(685,565)`. When Expert Bonus is active, its header is at
`(35,510)`–`(685,565)` and `Special Rewards (N left)` is initially at `(35,800)`–`(685,860)`. Both
layouts are read directly without scrolling.

`Not defined` probes the Expert Bonus header once on the first Special Rewards dialog of a task run. A
confirmed header persists `Exists` per profile. An inconclusive probe is transient `Not confirmed` and
uses the no-Expert mapping. Operators can set `Exists` or `Missing` when the Expert lifecycle is known.

In Special Rewards mode, the first successful count read becomes an in-memory budget for that task visit.
Each confirmed rally consumes one unit; failed, cancelled, and contested attempts do not. A zero budget
defers to daily reset. Later visits reuse the count for up to 30 minutes, never past the daily reset. A
remembered count that reaches zero does not end the day: a lost rally keeps its reward, so the game counter
is read again after the latest possible return. A terminal failed hunt action retains one workspace
diagnostic frame and logs its retry decision.

## Screen waits

Screens are waited for by their own control through `TemplateSearchHelper.awaitSettled`, bounded by time
so that fast and slow screen capture behave alike. A wait that ends without its screen sends no further tap
or Back; the normal failure retry applies. Rally and Deploy results are read from one frame each, with
the blocking dialogs first. World confirms a rally only on two frames without Deploy.

The open search tab is recognized by the white brackets around its icon. The reward-details icon is no
panel marker: it belongs to the target pop-up, which exists only after Search. Closing Reward Details
closes that pop-up too and leaves the search panel. The game keeps the tab and level, so the level is
read once per task visit.

A search right after a kill can find nothing and leaves the panel open. It is repeated once, and only
while the panel still shows the selected Polar tab.

The remaining fixed pauses have no marker: level changes (an unchanged level means the selector's end),
travel time, cost and troop numbers after a lineup change (old values look valid), and the flag strip.

Before each rally the tracked stamina is compared with the number under the profile picture, on the map
only. That small number sometimes loses a digit, so a difference above 5 is settled by the stamina dialog.

Colour checks (open tab, heroes-out badge) leave room for a dimmed screen. Level buttons, one-troop buttons
and OCR areas are fixed 720x1280 positions; when the game moves them, the hunt stops without a rally.

## Marches

A rally that fills up leaves at once, about 75 s after a 3-minute launch in live runs. The March Queue is
therefore first read 75 s plus the travel after Deploy, then again when its countdown says so. The
latest possible return stays the upper limit. The queue is read once per visit; the queue-full popup
covers a slot that another march takes in between.

Queue rows move up when an earlier march comes home. `PolarRally` recognizes its rallies by countdown and
travel time, never by row, and counts a doubtful row as its own. Tracking lives in memory, so a restart
forgets rallies that are still out.

A flag whose heroes are marching carries an orange badge. Selecting it leaves the hero places empty and
loses their stamina and speed bonus, so nothing is deployed with that flag. The other configured slots are
tried before the next look is scheduled.

One-troop rallies empty the lineup, add one troop and keep the heroes. Deploy turning grey and blue again
confirms both steps. The troop fell in the fight in live runs, which freed the march without a way back.
Winning depends on joiners; the setting is off by default.

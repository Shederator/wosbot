# Pet Skills

## Cooldown reading

Read a skill's remaining cooldown from the selected skill's bottom line,
`On cooldown: [Nd ]HH:MM:SS`, at `(120,1068)`-`(600,1110)` on the 720×1280
panel, after tapping its tile. The line has one size and position for every
skill. The small red tile timers wrap `1d` onto a second line over the pet art;
on 2026-12-05 they read Treasure as `55` and `81d22:40:13`, which rescheduled
Pet Skills about every minute. Accept a value only when it follows the
`cooldown` label and is a valid clock; otherwise use the 5-minute fallback.
The log names that fallback as the reason for the next visit, and the selected
panel is retained under `logs/snapshot/petskills/`.
Evidence: `pet-skill-selected-*-20261205.png` in `PetSkillsCooldownOcrFrameTest`.

## Gathering (Burden Bearer)

The skill instantly completes the next march that reaches a wilderness
resource tile (not Secured Alliance Gathering Nodes). While it waits, its tile
shows green `Active`. Any gathering march uses it, including regular Gather
marches. After a bonus march is sent, recheck in 5 minutes; when none could be
sent (no idle march, no troops, no node, blocked), recheck in 15 minutes
instead of looping world searches every minute.

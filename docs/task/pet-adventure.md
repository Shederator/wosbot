# Pet Adventure chests

The map shows at most three treasure pins. An idle pin is a coloured chest
with no pet portrait and no countdown. An occupied pin still shows the same
chest rim, plus a pet portrait and a dark timer pill under the marker.

`chestRed`, `chestPurple`, and `chestBlue` are rim crops, so they match both
idle and occupied pins. A start is only sent to a pin whose nearby countdown
template (`chestAdventureTimer`) is absent.

After Select Pet and Start, the accepted screen is the overlay whose subtitle
is `In Adventure` (`chestInAdventure`). That overlay with a full remaining
duration is a confirmed start, not an occupied-chest miss. The 2026-10-01
`start-outcome` frames are that overlay at 05:00:00 / 03:59:59 / 04:59:59.
The template keeps only the left part of the subtitle (`In Ad`): a large pet
such as the lion covers the rest, and the full-width template scored 60.6% on
the 2026-12-05 `in-adventure-lv3-lion.png` start frame.

If Start disappears and `In Adventure` is missing (for example the stamina
Obtain more sheet), the visit is unverified: the next run only claims and
re-reads, and does not tap Start. Daily attempts exhausted uses the game
reset.

## Completion scheduling

After a visit, read each running pin's countdown from its map pill: white
`HH:MM:SS` to the right of the clock hit, `(+12,-16)`-`(+130,+16)`. No tap is
needed. Schedule the next visit 30 seconds after the earliest countdown, but
never sooner than 1 minute. Evidence: `map-occupied-and-idle.png` reads
`02:50:49` and `02:50:51`.

Accept only a whole `HH:MM:SS` of at most 12 hours. Live pins keep that format
below one hour (20 of 20 reads on 2026-12-10 to 2026-12-12, from `03:59:43`
down to `00:11:33`), so shorter text is a partial read. The last minutes before
completion were not observed. A running pin that cannot be read may finish
first: return at the earliest readable countdown or the 2-hour fallback,
whichever is sooner. With no running pin, use the 2-hour fallback.

After the no-attempts message one Back does not always show the map again. On
2026-12-10 and 2026-12-12 three visits had just seen one or two running pins,
then read none and waited for the reset. Pins seen before the tap therefore
count as running but unreadable.

Before starting, read the map banner `Remaining attempts today: N` at
`(150,112)`-`(570,155)` (white text; no capital `O` in the glyph set so the
count reads as `0`). The game shows only the remaining count, not X/Y. At `0`,
or when Start shows the no-attempts message, send no Start. While anything is
running, return by the same rule to claim it; return at the game reset when
that is sooner or nothing is running. An unreadable banner does not block starts; the
no-attempts message remains the fallback.

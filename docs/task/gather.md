# Gather

## Rescheduling after a fill

The next gather check is the earliest march return, plus a 2-minute margin.
That time comes from the march queue read at the end of the run. That read can
fail on the screen a failed deploy leaves behind. On 2026-12-05,
`No deployable troops` was followed by an empty read, so Gather searched every
5 minutes (each search walking node levels 9 to 6) while the only march had
2h04m left.

When the end-of-run read fails, the march queue read from the start of the run
is used instead: first its earliest gather-march timer, then any slot's next
check. If no time is known, the routine retries after 15 minutes when it
stopped for no troops, and after 5 minutes otherwise.

# Minister of Education Appointment

Training can reserve the Minister of Education seat (+75% training speed,
+300 training capacity) through Events > Castle Battle > Appointment. The bonus
applies to batches started while seated, so free queues wait for the slot and
then train full batches; they never start a normal-speed batch just before it.

Slots are fixed 30-minute UTC windows. Rows carry no date: the list starts at
the running window and continues past midnight under a date header, so an
undated row resolves to its next occurrence that has not ended. The Quick Apply
popup and the "Successfully reserved: HH:MM-HH:MM" summary repeat the range;
the popup also shows the date, and its toggle can switch the line to device
local time, which the routine switches back to UTC before reading.

Quick Apply only offers the earliest reservable window. When that window starts
before the queues are free, the routine scans the list for the first row whose
occupant reads "None" and taps that row's Apply, then the detail page's Apply.
A slot is used only when the queues would idle for at most one hour waiting for
it; longer waits train at normal speed instead.

A seated minister keeps the seat until the next registered window starts; the
seat can also be given up with Relieve. While this account is seated the dialog
shows Relieve beside a left-shifted Quick Apply, and the routine trains
immediately. A future reservation shows Unreserve instead. After a State vs
State win the president can block applications from the other state; the
routine then finds no Quick Apply or free row and trains without the bonus.

Evidence: saved frames under
`modules/tasks/src/test/resources/city/minister/` (720x1280, 2026-12-11, player
names and avatars blanked) and a live run that reserved a slot with Quick Apply
and trained all three queues inside it. The row Apply path and the blocked
state have no live confirmation yet.

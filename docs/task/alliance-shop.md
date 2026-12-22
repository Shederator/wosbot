# Alliance Shop

Opening the shop always resets the view to the Today tab and its top nine
cards, regardless of the tab or scroll position used during the previous visit.

At 720×1280, the Today and Week labels remain visible on both tabs. Their pale
selected backgrounds and darker inactive backgrounds, together with the label,
identify the active tab. The measured samples assume the standard viewport.

Week is assumed to contain at most nine visible cards. Today is assumed to have
four rows: the first nine cards are scanned at the top, then the last three
after a 427-pixel swipe (about one and a half card heights) and a 500 ms settle.
The game clamps an overlong swipe at the list boundary and animates the cards
into view. The routine measures viewport movement from overlapping image
regions and verifies that the last row is fully visible; it does not require an
exact displacement. Returning to the top uses the same overlong swipe in the
opposite direction and confirms movement without an exact pixel target.

Each tab is inventoried independently. Today is inventoried first, scanning its
top nine cards and then its last three after one swipe. The routine keeps a
mirror for every position with its one-based row and column, recognized item,
zero-based configured priority, price, quantity, and state (`AVAILABLE`,
`INELIGIBLE`, `SOLD_OUT`, `PURCHASED`, `UNAFFORDABLE`, `UNKNOWN`, or
`UNRECOGNIZED`). It processes Today offers by configured priority, then lowest
price and position, before switching to Week. Week is then inventoried and
processed the same way without scrolling. Purchases use the validated inventory without re-reading the card. It changes a card to `PURCHASED`
only after the coin balance decreases. During purchase processing, the Today
viewport moves only when the next card is outside the visible row group.

Weekly-only Mythic Hero Shards, Pet Food, Pet Chest, and Transfer Pass use fixed
candidate positions: 2, 3, 4, and 5 with expert, followed by legacy positions 1,
2, 3, and 4. The routine checks the item image at both candidates first. If
neither matches, a sold-out marker is accepted only at the position of the
confirmed expert layout, or at the legacy position after another fixed item
confirms that layout; otherwise the outcome remains unconfirmed. Saved expert-layout frames cover
both chest states; legacy positions have synthetic-frame coverage only.

Saved frames cover selected tab colors, fixed-item and VIP templates, and the
measured Today scroll. `AllianceShopSavedFrameInventoryTest` replays the saved
Today top and scrolled frames through item matching and OCR: it confirms the
VIP 10 offer at card 3 is sold out and the offer at card 7 costs 600 with
quantity 5. It also checks the simulated purchase order for the two last-row
Advanced Teleports and March Recall against their recognized prices and quantities. Live logs confirm
Today-then-Week inventory and weekly purchases, but do not yet confirm a
purchase from Today's last row or the legacy weekly layout.

Pet Chest and Pet Food have independent per-profile daily unit limits; zero means
unlimited. A persisted reservation counts against the limit before confirmation,
and remains after an unknown outcome. A reliably unchanged balance releases it.
The counters reset at 00:00 UTC.

The task retries a visit with unresolved errors after five minutes. It increments
the failed-visit count when a failed visit confirms no purchases; a visit with a
confirmed purchase does not increment or clear that count. A clean visit clears
the count. After four counted failures, the task sets its next run to one minute
after daily reset. A completed scan is also scheduled after the daily reset.

Alliance Tech can request an immediate shop run when its post-donation coin check
is strictly greater than `Min Coins to Activate`, even if the shop's saved next
run is later. While the same task instance is running, its in-memory
`deferredUntil` guard defers that request to the reset after `COMPLETED_SUCCESS`
or `COMPLETED_RETRY`, without opening the shop. The guard and retry count are not
persisted across Frostguard process restarts. After a restart, Alliance Tech's
immediate request can therefore replace the saved next-run time and start a new
visit before reset. Live account logs confirm both the same-process deferral and
the post-restart early visits.

An unaffordable eligible offer is not an unknown purchase: the task checks other
eligible offers and can wait for Alliance Tech to request another run after its
coin check. An unconfirmed purchase balance stops further purchases; a confirmed
decrease records the purchase. Shop enablement is checked before each visit.
When a visit reports an incomplete outcome, the queue retains the next time
chosen by the task.

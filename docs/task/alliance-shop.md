# Alliance Shop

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
processed the same way without scrolling. Before purchase, the routine
revalidates item identity, price, and stock. It changes a card to `PURCHASED`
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
measured Today scroll. A configured item has not yet been captured in the last
row. Live account-log confirmation of the per-tab inventory and its position
and state transitions remains outstanding.

The task retries a visit with unresolved errors after five minutes, and defers
after four visits without confirmed purchases until one minute after daily reset.
A completed scan is scheduled after the daily reset. If eligible offers are
unaffordable, Alliance Tech can trigger another check when coins increase.
The retry budget is held only in memory. An unconfirmed purchase balance stops
further purchases; a confirmed decrease records the purchase. Shop enablement is
checked again before each visit. The queue retains the next time chosen by the
task when the visit reports an incomplete outcome.

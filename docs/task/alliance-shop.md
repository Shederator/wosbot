# Alliance Shop

At 720×1280, the Today and Week labels remain visible on both tabs. Their pale
selected backgrounds and darker inactive backgrounds, together with the label,
identify the active tab. The measured samples assume the standard viewport.

Week is assumed to contain at most nine visible cards. Today is assumed to have
four rows: the first nine cards are scanned at the top, then the last three
after a 427-pixel upward swipe and a 500 ms settle. The displacement is measured
from overlapping image regions; an unconfirmed swipe or clipped last row causes
a retry. The routine resets Today to the top before scanning or returning to an
offer. Offers are compared by unit price within each configured item priority;
item identity, price and stock are checked again before purchase.

Weekly-only Mythic Hero Shards, Pet Food, Pet Chest, and Transfer Pass use fixed
candidate positions: 2, 3, 4, and 5 with expert, followed by legacy positions 1,
2, 3, and 4. The routine checks the item image at both candidates first. If
neither matches, a sold-out marker at either candidate is sufficient; otherwise
the outcome is unknown and triggers a retry. Saved expert-layout frames cover
both chest states; legacy positions have synthetic-frame coverage only.

Saved frames cover selected tab colors, fixed-item and VIP templates, and the
measured Today scroll. A configured item has not yet been captured in the last
row, and live account-log confirmation of the resulting purchases remains
outstanding.

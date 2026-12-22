# VMOS Cloud workflows

These standalone Task Center templates target the English 720 × 1280 game layout. They run outside the desktop application's scheduler. Building them performs no cloud or game actions.

## Build and test

Run from `tools/vmos/workflows` with Python 3.11+, Node.js 18+, Bash, awk and gzip. The receiver tests open a temporary loopback listener. All provider calls in tests are simulated.

```sh
python3 src/build.py
node test/replay.cjs
node test/graph.cjs
python3 test/phone.py
node test/timer-stress.cjs
(cd receiver && python3 -m unittest -q)
```

The builder writes twelve independent JSON files to the ignored `flows/` directory. Test by importing each into a separate blank process. Preserve existing scripts. Begin with RuntimeCheck and require INTERPOLATION_OK in the actual log. Run one workflow at a time. A successful VMOS status can also mean a safety check stopped the script.

| Workflow | Purpose and limits |
| --- | --- |
| RuntimeCheck | Verify variable substitution and the necessary Android tools without opening the game. |
| DismissOfferCheck | Locate a single supported close button and confirm it on a second sample without tapping. |
| DismissOffer | Dismiss at most one supported Legend or Infantry offer. Recheck foreground, geometry, window identity and the result. |
| Daily | Check Growth and Daily, claim recognized green earned rewards and exit. No tutorial or free-form map taps. |
| CityIncome | Check a visible idle chest twice and verify the full nine-hour claim. |
| GatherMeat | Look for a free level 5 meat tile and send one formation. A march indicator cannot confirm delivery. |
| CityTimers | Read the Embassy upgrade and Defensive Formations V timers twice. Never start an upgrade. |
| T10Clock | Read all three camp timers and save corroborated deadlines. |
| T10 | Collect and restart one due, supported camp. Requires tier X, the 857 batch layout and the blue timed action with ordinary resources. Infantry completion is unsupported. |
| Intel | Check one eight-mission batch and the stamina display before executing and claiming. |
| PetCheck | Inspect the level 1 treasure and selected pet. Stops before spending stamina. |
| Trek | Recheck the free ten-supply option, then look for a cooldown. |

The nine game workflows embed the offer check. A recognized offline-income confirmation also needs two matches. Stop on unexpected exits, account conflicts or changed costs. Do not enable unattended execution based on offline tests. Unknown screens, other locales and other resolutions have no positive validation.

## Clock and receiver

The clock is a Unix timestamp followed by three pairs of finish time and delay in seconds. Delays range from 60 to 240 seconds. Nearby deadlines are spaced at least 90 seconds apart. The phone rejects readings older than 90 minutes. A task may spend up to 69 seconds waiting outside the game before its deadline.

By default the clock stays on the phone. To build for a private receiver, set `VMOS_RECEIVER_IP` to its verified IPv4 address before building. Keep the corresponding access header in `/data/local/tmp/wos-t10-v1/receiver.auth` with owner-only permissions. No credentials belong in the JSON files. Existing installations with a different state directory must use their original configuration or be provisioned separately.

The optional [HTTPS receiver](receiver/README.md) starts in record-only mode. A clock read cannot schedule work without a separately configured live receiver. Review the saved executable content using `python3 src/readback.py T10Clock SCRIPT_ID` with the VMOS CLI on PATH or in `VMOS_CLI`. Treat the result as import verification only.

## Test evidence

The calibration data consists of sampled button, label and digit patterns. The portable tests assemble synthetic scenes from those patterns. The same replay checks were also run against 116 private layouts. Those captures, device identifiers, deployment settings, cloud exports and generated templates stay outside Git.

The previous offer guard dismissed an Infantry offer on a live device. Earlier resource and mission scripts also ran on the device. The newly generated set has offline validation only. In particular, an observed return to Android Home during startup remains unresolved. The missing Infantry reference and game exits must be addressed before activating training.

## Local event tracker

Run `python3 tracker/build.py` and open `dist/WOS.html`. The sample shows a 90-day calendar with projected events, three queues, a spending log and net troop progress. The companion `dist/WOS-projected.ics` contains tentative entries without alarms.

The build uses `tracker/example.json` when no private input is present. For a private build, save its two objects separately as `records/facts.json` and `records/clock.json`. Keep those inputs, generated pages, exported backups and any receipts private. Calendar dates use UTC. The page never contacts the game or changes a schedule.

Run `node test/tracker.cjs` after building the example. The optional `browser` argument uses an existing Playwright and headless Chromium installation for offline interaction tests.

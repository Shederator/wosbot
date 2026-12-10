# Android port — baseline and acceptance gates

Upstream: Frostguard (AGPL-3.0-only). Preserve LICENSE, attribution and original main branch. Baseline tree: 2fd2c35290ffeed05d331690606caf4454b56a08.

## Registered task identifiers (61)

- [ ] `GAME_ANALYTICS_LABYRINTH` — Android execution parity not verified
- [ ] `GAME_ANALYTICS_POWER` — Android execution parity not verified
- [ ] `HERO_RECRUITMENT` — Android execution parity not verified
- [ ] `EXPERT_AGNES_INTEL` — Android execution parity not verified
- [ ] `EXPERT_ROMULUS_TAG` — Android execution parity not verified
- [ ] `EXPERT_ROMULUS_TROOPS` — Android execution parity not verified
- [ ] `EXPERT_SKILL_TRAINING` — Android execution parity not verified
- [ ] `NOMADIC_MERCHANT` — Android execution parity not verified
- [ ] `BANK` — Android execution parity not verified
- [ ] `SHOP_MYSTERY` — Android execution parity not verified
- [ ] `GATHER_RESOURCES` — Android execution parity not verified
- [ ] `GATHER_BOOST` — Android execution parity not verified
- [ ] `STOREHOUSE_CHEST` — Android execution parity not verified
- [ ] `BAKERY_FARM_COLLECT` — Android execution parity not verified
- [ ] `WAR_ACADEMY` — Android execution parity not verified
- [ ] `CRYSTAL_LABORATORY` — Android execution parity not verified
- [ ] `CITY_UPGRADE_FURNACE` — Android execution parity not verified
- [ ] `CITY_UPGRADE_PRIORITISE_FURNACE` — Android execution parity not verified
- [ ] `CITY_SURVIVORS` — Android execution parity not verified
- [ ] `TRAINING_TROOPS` — Android execution parity not verified
- [ ] `RESEARCH` — Android execution parity not verified
- [ ] `VIP_POINTS` — Android execution parity not verified
- [ ] `MAIL_REWARDS` — Android execution parity not verified
- [ ] `DAILY_MISSIONS` — Android execution parity not verified
- [ ] `INTEL` — Android execution parity not verified
- [ ] `CHIEF_ORDER_RUSH_JOB` — Android execution parity not verified
- [ ] `CHIEF_ORDER_URGENT_MOBILIZATION` — Android execution parity not verified
- [ ] `CHIEF_ORDER_PRODUCTIVITY_DAY` — Android execution parity not verified
- [ ] `EXPLORATION_CHEST` — Android execution parity not verified
- [ ] `DO_EXPLORATION` — Android execution parity not verified
- [ ] `LABYRINTH` — Android execution parity not verified
- [ ] `TREK_SUPPLIES` — Android execution parity not verified
- [ ] `TREK_AUTOMATION` — Android execution parity not verified
- [ ] `PET_ADVENTURE` — Android execution parity not verified
- [ ] `PET_SKILLS` — Android execution parity not verified
- [ ] `LIFE_ESSENCE` — Android execution parity not verified
- [ ] `LIFE_ESSENCE_CARING` — Android execution parity not verified
- [ ] `BEAST_HUNTING` — Android execution parity not verified
- [ ] `ARENA` — Android execution parity not verified
- [ ] `EVENT_POLAR_TERROR` — Android execution parity not verified
- [ ] `EVENT_BERSERK_CRYPTID` — Android execution parity not verified
- [ ] `BEAR_TRAP` — Android execution parity not verified
- [ ] `ALLIANCE_AUTOJOIN` — Android execution parity not verified
- [ ] `ALLIANCE_TECH` — Android execution parity not verified
- [ ] `ALLIANCE_SHOP` — Android execution parity not verified
- [ ] `ALLIANCE_PET_TREASURE` — Android execution parity not verified
- [ ] `ALLIANCE_CHESTS` — Android execution parity not verified
- [ ] `ALLIANCE_TRIUMPH` — Android execution parity not verified
- [ ] `ALLIANCE_MOBILIZATION` — Android execution parity not verified
- [ ] `ALLIANCE_CHAMPIONSHIP` — Android execution parity not verified
- [ ] `EVENT_TUNDRA_TRUCK` — Android execution parity not verified
- [ ] `EVENT_HERO_MISSION` — Android execution parity not verified
- [ ] `MERCENARY_EVENT` — Android execution parity not verified
- [ ] `EVENT_JOURNEY_OF_LIGHT` — Android execution parity not verified
- [ ] `EVENT_MYRIAD_BAZAAR` — Android execution parity not verified
- [ ] `FISHING_MINIGAME` — Android execution parity not verified
- [ ] `INITIALIZE` — Android execution parity not verified
- [ ] `SKIP_TUTORIAL` — Android execution parity not verified
- [ ] `CREATE_CHARACTER` — Android execution parity not verified
- [ ] `TEST_HOOK_LOOP` — Android execution parity not verified
- [ ] `DUMMY_TASK` — Android execution parity not verified

## Platform migration gates

- [ ] Audit Java 21 APIs and desktop-only imports across all modules.
- [ ] Android MediaProjection with explicit user consent, foreground service, frame normalization to 720x1280; stop on permission revocation.
- [ ] Accessibility gesture adapter with explicit user enablement; serialized taps and swipes; no root assumption.
- [ ] Android OpenCV and Tesseract; compare against original templates (464 PNGs at baseline) and OCR fixtures.
- [ ] Preserve scheduling, march availability/countdowns, stamina, retries, preemption, account switching and persisted configuration.
- [ ] Audit desktop-only analytics capture, watcher, custom Java compiler, updates and emulator lifecycle separately; no silent removal.
- [ ] Arabic/English UI; game OCR language remains English until other languages validated.
- [ ] Preserve upstream 291 Java test files; run baseline and platform regression tests.
- [ ] Build APK in CI, then validate on physical Android device. A successful build is not task parity.

No Android runtime implementation or APK is claimed by this document.

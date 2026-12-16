# FC27 file-backed shader pool A/B test

This branch is an isolated performance experiment for title ID `0100C49025D3E000`.

## Change

`dm/games/0100C49025D3E000/game.tsv` sets `mem_fileback off`. The generated profile therefore defaults `DM_MEM_FILEBACK` off for FC27 only. An explicit `DM_MEM_FILEBACK=1` in the app's `env.txt` overrides the profile and must be removed for this test.

## Why this test exists

The Vivo T3 Pro log from 2026-12-16 reported 68.8 MiB of file-backed shader pools. Two long frames coincided with 249 and 432 major page faults and 0.3 / 0.2 MiB of file reads. The renderer source documents file-backed pool page-ins as a possible source of major-fault stalls on Android. This is a testable hypothesis, not a confirmed FPS fix.

## Validation

1. Install the separate `Peanuts Native FC27 Test` APK; it uses package `dev.nxnative.android.fc27test` and does not replace the main app.
2. Keep the same driver, graphics settings, match/scene, and 30 FPS cap as the control run.
3. Start FC27 fresh and confirm the log says file-backed pools are off for this game.
4. Compare 5-second pace windows and long-frame lines: FPS, recording-to-GPU-end p50/p90, replay recording, major/minor page faults, file reads, and memory availability.
5. Keep this profile change only if the repeated run lowers major-fault spikes and improves frame pacing without memory-pressure regressions.

This branch does not change the main app's profile or any other game's settings.

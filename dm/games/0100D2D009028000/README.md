# INSIDE (`0100D2D009028000`)

Base 1.0.0 (v0) and update 1.0.3 (v196608); the shader tables are built against 1.0.3. SDK 3.5.2. Unity (IL2CPP), NVN graphics. Modules `main`, `subsdk0` and `sdk`.

## Status

Boots and plays on Android with a Turnip driver. Two runs from a new save into player control lasted about 8 and 9 minutes (2026-12-05). An additional run on 2026-12-07 reached frame 17,378 at 590.08 s (about 9.8 minutes) at the game's own 30 fps; it was stopped by the user. That log has no crash, GPU hang or device-lost line. No shader was missing from the library in the runs. The Qualcomm system driver draws coloured blocks and lost the GPU after about 80 s (below).

- **Frame rate.** The game asks for present interval 2 itself (`WindowInitialize ... interval 2`), so it runs at 30 fps on a 60 Hz panel, and the profile sets no frame-rate key: the game keeps its own pacing ([FPS-METHODS.md](../../../peanuts/docs/FPS-METHODS.md), method J). In the 9-minute run at that pacing: 36 frame-rate readings, median 30.0 fps; frame time median 33.3 ms, the slowest 300-frame window's p95 51.3 ms; 45 of 15,888 frames dropped, 18 of them in the window up to frame 600, after the first level load. Game speed was not measured.
- **60 fps is not offered.** A run with `DM_PRESENT_INTERVAL=display` (interval 1) reached 60 fps (median 59.9, readings 44.2 to 63.1), but dropped 2,007 of 25,906 frames, with p95 up to 51.2 ms per 300-frame window. Whether the game steps by elapsed time at 60 was not measured, so no cap is offered.
- **Load.** The original two runs each have one frame of about 4.9 s at 14 to 19 s (a load: over 5 s of CPU time across the game's threads and about 134,000 page faults).
- **Memory.** The earlier runs recorded a 1,992 MiB peak footprint. The newer 590 s log does not contain periodic total-PSS samples; a 30-minute memory soak is still open. The profile's `mem_used` is calculated from the rewritten Android pack, not measured at runtime; the guest reservation and alias sizes remain survey estimates (see [Memory](#memory)).
- **Audio (590 s run).** 62,000 audio callbacks were logged, with 82 underruns and 851.5 ms total zero-padded audio. The run's thermal status varied from 1 to 4.

## Tested on

- vivo V2404: Snapdragon 7 Gen 3 (Adreno 720), 7.1 GiB of RAM reported, Android 16.
- Drivers: Turnip 27.0.0-R2 (Mesa 27.0.0-devel, git-2648b2059f, Vulkan 1.4.367) for the gameplay runs; the Qualcomm system driver (Vulkan 1.3.128, version `0x802a4001`, built 2025-11-28) for one run.
- The app log records an unknown host commit (`DM_BUILD_COMMIT=unknown`), shader chain `cdcf140b1558`, and build ID `AC413CB004FE9940` (1.0.3). The 1.0.3 `.nup` was imported and packed by the app itself: `job.json` says `own_pack: true`, and `pack.log` shows `pack_android.py` run with `--made-by app 1.0.0`.
- **System driver:** coloured blocks over the fog and the light shafts (two screenshots on the pull request), then a GPU hang at frame 2,108, about 78 s in (`vk: GPU hang: a submission returned -4`), under thermal status 2. A cool-start run and the two suggested Qualcomm workarounds have not been tested; whether heat played a part is not known.

## Builds

| Version | `main` | `subsdk0` | `sdk` |
|---|---|---|---|
| 1.0.0 (`v0`) | `257ff7eddedd1e46a72518fabe401eda` | `3db21e02d97a3ffaaae2ee0053a1bfb0` | `2c478941dc5a7fb745c31b92bc1f7ddf` |
| 1.0.3 (`v196608`) | `ac413cb004fe9940b127b59fbb2c65d8` | `3db21e02d97a3ffaaae2ee0053a1bfb0` | `2c478941dc5a7fb745c31b92bc1f7ddf` |

Only 1.0.3 was run.

## Shaders and Prepare

- The shaders come from the game's files: Unity's shader data in the RomFS (`/Data/`) and in `main`. `shader_map.tsv` has 2,250 keys over both builds (1,151 vertex, 1,087 pixel, 12 compute); 4 are in 1.0.0 only (`shader_optional.tsv`). The 1.0.3 split found 2,246 shaders (12 compute, 1,085 pixel, 1,149 vertex); the shader log reports all 2,246 checked successfully.
- `shader_files.tsv` names the five RomFS files that contain the shaders, so a phone's Prepare can scan only those files.
- The 1.0.3 full split scanned all 972 RomFS files in 21.562 s (exit 0), finding 2,246 shaders: 1,149 vertex, 1,085 pixel and 12 compute. The targeted Prepare split scanned only the five files in `shader_files.tsv` in 3.947 s (exit 0). All five output tables (`shader_map.tsv`, `shader_facts.tsv`, `shader_pairs.tsv`, `pso_pairs.tsv` and `shader_files.tsv`) are byte-for-byte identical between full and targeted runs. The targeted run also reports a match to the v196608 profile after accounting for the four v0-only optional keys.
- The stripped Unity `Shader` type hash `a70f7abc6586fb35b3a0641aa81e9375` is now registered with the existing `SHADER_5_5` layout (Unity 5.6.4p1). The known-tree regression tests and the Unity-focused test suite pass (15 tests). The layout addition is covered by `dm/gfx/tests/test_unity_known_trees.py`.
- `pso_manifest.tsv` has no rows: no Mac recording was made. A Turnip run's `vk_pipelines.keys` is attached to the pull request for the prewarm seed.

## Memory

`main.npdm` directly confirms `sys_resource 0` and a 39-bit address space; `game.tsv` now records both facts. `mem_used 0x4800000` (72 MiB) is calculated with `profile_guess.mem_used` from the app's rewritten 1.0.3 Android pack: `main` 50.03 MiB, `subsdk0` 7.11 MiB and `sdk` 10.41 MiB, rounded by the profile tool to 68 MiB plus 4 MiB. This is a pack-size calculation, not a runtime measurement. `mem_reserve 0x100000000` and `mem_alias 0x10000000` are the survey's 4 GiB / 256 MiB layout estimate for a game with no system resource that imports `SetMemoryHeapSize`; they have not been validated by a runtime memory-layout trace. The host expands a 39-bit game's alias reservation to 64 GiB on non-iOS, without committing that whole range.

## Depth mode

The unverified `depth_mode zero` override is removed: no supplied trace establishes that INSIDE calls `nvnDeviceSetDepthMode` with `zero`. Omitting the key uses the profile default `gl` (near = -w) for offline pipeline archives; `zero` means near = 0. At runtime the host follows the mode selected by the game. No Mac PSO recording or prewarm manifest is available to justify building an offline archive for `zero`.

## Open

- The prepared 123-second `smoke.tsv` route has not yet been played back on the PR-head build; playback confirmation remains open.
- The app logs do not record the host commit; a run built from the PR head is needed to tie gameplay evidence to the reviewed code.
- A continuous 30-minute Turnip R2 run from a fresh pipeline cache, with total PSS sampled every few minutes, is still needed.
- Game speed not measured, at 30 or 60 fps; the base build 1.0.0 was not run.
- The Qualcomm system driver's coloured blocks and GPU hang are not diagnosed; no cool-start or workaround A/B test is available.
- The guest memory reservation has not been validated at runtime.
- Not run on the AYN Thor or another Android phone, on the Mac or on an iPhone.

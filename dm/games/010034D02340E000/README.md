# Pokémon Leaf Green Version (`010034D02340E000`)

Base game only (`v0`); no update build is listed. The profile has `main`, `subsdk0` and `sdk`, and its ROMFS marker is `LeafGreen_e.gba`. The exact game software version, SDK version and emulator engine/version have not yet been established from the available survey. The profile identifies runtime GLSLC shader compilation and uses the NVN path.

## Status

An earlier Android test APK was reported to run both FireRed and LeafGreen well. A newer test APK containing both profiles was built and APK-verified at commit `fde4ca1282fc3e03fdb63449d9f45e38fdcc0667`, but that newer APK has not yet been tested on a phone. This profile remains provisional: the device evidence, full shader coverage and memory estimates are not complete.

## Tested on

- Earlier Android test APK: the tester reported that FireRed and LeafGreen ran well.
- The device model, GPU driver/version, exact APK commit, per-game logs and measured performance from that earlier run were not preserved with this profile.
- The newer APK at `fde4ca1282fc3e03fdb63449d9f45e38fdcc0667` was built and verified by CI; no phone run is recorded for it yet.

## Builds

- `v0`: base game; no update build is included. The exact displayed game version was not identified in the available survey.
- `main`: `a8dd9bcc29745ae5be9635a11a42dcbd`
- `subsdk0`: `cd3cc7e5082efeca93bd5d39ff3c17b9`
- `sdk`: `8bfebccd6f5c1392597b364b9ab22a8d`

## Runtime shaders

The profile enables Android runtime GLSLC capture (`runtime_shader_bootstrap 2`); `2` is the minimum number of captured outputs needed for the bootstrap build, not the total shader count or proof of complete scene coverage. The scripted input sequence is `capture_keys 8:A*45/3`. Runtime capture outputs were reported during the initial bring-up. The checked-in static shader map and pair tables currently contain no game shader rows, and the PSO manifest has no entries. Full shader coverage across later scenes has not been measured or recorded.

## Memory

- `sys_resource 0x200000` and `address_space 39` come from the NPDM.
- `mem_used 0x6a00000` is based on the rewritten module images (about 102 MiB) plus a 4 MiB margin.
- `mem_reserve 0x210000000` and `mem_alias 0x118000000` are provisional profile estimates, not measured phone-RAM requirements.

## Open

- Confirm the game's displayed software version, exact SDK version and emulator engine from the source survey.
- Test the latest APK on a phone and preserve the full per-game log, APK commit, device, GPU driver, scenes reached and performance.
- Record a repeatable smoke route from a real run.
- Verify runtime shader coverage beyond the scripted capture sequence and add PSO data only when supported by a recorded run.
- Validate the guest memory reservation/alias estimates with runtime evidence.

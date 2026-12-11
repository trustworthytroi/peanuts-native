# Pokémon Leaf Green Version (`010034D02340E000`)

Base build only (`v0`). The profile has `main`, `subsdk0` and `sdk`; its ROMFS marker is `LeafGreen_e.gba`. The exact SDK version and the emulator engine/version have not yet been established from the source survey. The current profile identifies runtime GLSLC shader compilation and uses the NVN path.

## Status

The initial Android test APK was exercised with FireRed and LeafGreen; the tester reported that both games run well. The per-game logs, exact APK commit, device/driver details and measured performance were not included with this profile, so this is recorded as a successful initial gameplay check rather than a cross-device validation. `readiness.tsv` therefore remains `bring-up`: that status warns on every phone until the broader bring-up evidence is complete.

## Build

| Module | Build ID |
|---|---|
| `main` | `a8dd9bcc29745ae5be9635a11a42dcbd` |
| `subsdk0` | `cd3cc7e5082efeca93bd5d39ff3c17b9` |
| `sdk` | `8bfebccd6f5c1392597b364b9ab22a8d` |

The only committed package row is `v0`; no update build is listed.

## Runtime shaders

The profile enables Android runtime GLSLC capture (`runtime_shader_bootstrap 2`) and starts its capture input sequence with `capture_keys 8:A*45/3`. Android capture outputs were found during bring-up. The checked-in static shader map and pair tables currently contain no game shader rows, and the PSO manifest has no entries. The initial gameplay check is positive, but complete shader coverage across later scenes has not been measured or recorded here.

## Memory

- `sys_resource 0x200000` and `address_space 39` come from the NPDM.
- `mem_used 0x6a00000` is based on the rewritten module images (about 102 MiB) plus a 4 MiB margin.
- `mem_reserve 0x210000000` and `mem_alias 0x118000000` remain profile estimates, not measured phone-RAM requirements.

## Open

- Identify the exact SDK version and emulator engine from the original game files/survey.
- Preserve the per-game Android log and test-build identity; record the device, GPU driver, scenes reached and performance.
- Verify runtime shader coverage beyond the scripted capture sequence and add PSO data only when supported by a recorded run.
- Validate the guest memory reservation/alias estimates with runtime evidence.

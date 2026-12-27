# Two-way sync between the source repo and this one

The playable source lives on AtomGit/GitCode (`aztcd/halo2-android-debug`, branch
`main`). This GitHub repository keeps the decompilation as it is and carries the
port's additions on the `debug` branch, so nothing here has to be kept in step by
hand: the Android build reads the source straight from AtomGit.

| Where | Branch | Holds |
| --- | --- | --- |
| AtomGit / GitCode `aztcd/halo2-android-debug` | `main` | The full source, the port and the developer switches. This is the source of truth. |
| GitHub `zay448345045/halo2-decompiled` | `main` | The decompilation, untouched by the port work. |
| GitHub `zay448345045/halo2-decompiled` | `debug` | The port's patches and this note, so the work is visible from GitHub too. |

## How the two sides stay in step

1. The port's changes are made on AtomGit `main`.
2. `git diff <base>..HEAD` over `port/` becomes `PORT-CHEATS.patch` here.
3. `android.yml` clones AtomGit `main` on every run, so the APK always matches
   the newest source; this branch never feeds the build.
4. Nothing on GitHub `main` is rewritten and no existing file is removed, so a
   merge from `debug` is never forced.

## PORT-CHEATS.patch

Nine commits, 11 files, +267 lines, none of them under `src/` — the retail byte
matching stays intact.

| File | What it adds |
| --- | --- |
| `port/compat/not_x86/app_internal.h` | `cheats` in the session the host and the image share |
| `port/compat/not_x86/app.h` | `port_cheat_set` / `port_cheat_state` on the host side |
| `port/compat/not_x86/app.c` | The mask itself, behind the pad lock |
| `port/cheats/cheat.h` | The switch bits and the two entry points |
| `port/cheats/cheat.c` | Reads the mask each frame and logs every change |
| `port/cheats/cheat_effects.cpp` | The effects, calling the game's own `object_heal` and `object_start_shield_overcharge` for the players in the session |
| `port/graphics/graphics_present.c` | The per-frame call, Android only |
| `port/android/app/bridge.c`, `app/java/Bridge.java` | The JNI methods the panel calls |
| `port/android/app/java/DeveloperPanel.java`, `Play.java` | The `Cheats` button grid and the state refresh |

## The switches

`DEV` → `Cheats` holds eight buttons: God, Shield, Ammo, 1-Hit, Noclip, Kill all,
Skip level and All. A filled dot means on. God and Shield are live: every frame
the port heals each player's unit and starts the overshield again. The remaining
switches record their state, log it, and reach the frame — their effects are the
next piece of work, not a claim of this one.

## Building

Actions → `Android build` → Run workflow. The workflow needs no patch: it clones
`https://atomgit.com/aztcd/halo2-android-debug.git`, builds with NDK
27.3.13750724, and uploads `halo2.apk` to a release tagged `android-<run>`.
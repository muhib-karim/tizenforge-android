# TizenForge Android host (PoC)

Small Android wrapper that runs the static aarch64 `tizenforge` CLI on a phone, on the
same Wi-Fi as the TV. It is a scaffold for
[TizenForge issue #16](https://github.com/TizenForge/tizenforge/issues/16) and covers
the **no-root** path only: `check`, `install <apk>`, `setup --no-root`.

## How it works

- The TizenForge release binary is packaged as
  `app/src/main/jniLibs/arm64-v8a/libtizenforge.so` and extracted by Android into
  `applicationInfo.nativeLibraryDir`.
- The app runs `ProcessBuilder(File(applicationInfo.nativeLibraryDir, "libtizenforge.so").absolutePath, ...args)`.
  Android permits execution from the read-only native library directory without root;
  it does not need to exec from the writable app files directory (which Android 10+
  blocks anyway). `android:extractNativeLibs="true"` and `useLegacyPackaging = true`
  make sure the file is present on disk.
- Commands issued:
  - **Check TV**: `libtizenforge.so check <ip>`
  - **Install APK**: Storage Access Framework picker → copy content URI to
    `cacheDir/install.apk` → `libtizenforge.so install <cacheDir>/install.apk`
  - **Set up (no root)**: `libtizenforge.so setup --no-root --yes --on-failure stop <ip>`
- Output: stdout and stderr are merged with `redirectErrorStream(true)` and streamed
  into the console as chunks arrive. Exit code 0, 1, 2 and 3 are shown. Exit code 3
  opens a "Restart the TV" dialog whose **Re-run** button re-runs the same command.
- Environment passed to the CLI (verified against the reference source under
  `ref/tizenforge`, commit `b8f7869`):
  - `TV_HOST=<ip>` (`cli.rs` `require_host`; `check`/`setup` also get the address as a
    positional argument)
  - `HOME=<filesDir>` (`bootstrap.rs` looks for `~/.ssh`; config/cache/state fall back
    to `$HOME`)
  - `XDG_CONFIG_HOME=<filesDir>/config` (`config.rs` appends `/tizenforge`)
  - `XDG_STATE_HOME=<filesDir>/state` (`setup/record.rs` appends `/tizenforge`)
  - `XDG_CACHE_HOME=<filesDir>/cache` (`paths.rs` appends `/tizenforge`)
  - `TMPDIR=<filesDir>/cache/tmp` (Rust `std::env::temp_dir()`)
  - `XDG_RUNTIME_DIR` is not set because the CLI does not reference it.
- `EXIT_RESTART = 3` is in `crates/tizenforge/src/setup/mod.rs`; currently it is
  reachable in the root bootstrap flow. The dialog handler covers every command, so
  `--no-root` will benefit if a restart step is added there later.

## Build status

`./gradlew assembleDebug` succeeds with JDK 17, Android SDK Platform 35 and
build-tools 35.0.0 (verified on a Colab CPU session): without the binary the APK is
about 0.8 MB; with `libtizenforge.so` from `tizenforge-aarch64-linux` v0.2.3 it is
about 4.6 MB and the merged manifest has `extractNativeLibs=true`. `lintDebug` passes
with warnings only. Not yet tried on a phone or against a TV (exec from
`nativeLibraryDir`, SAF picker, local-network permission).

## Where to put the binary

No binary is committed. Download the aarch64 **static** Linux release asset from
https://github.com/TizenForge/tizenforge/releases (latest verified release `v0.2.3`:
asset `tizenforge-aarch64-linux`), then:

```sh
mkdir -p app/src/main/jniLibs/arm64-v8a
cp /path/to/tizenforge-aarch64-linux app/src/main/jniLibs/arm64-v8a/libtizenforge.so
```

`.so` is only Android's naming convention for executable native files; the file is
the CLI ELF, not a shared library. Do not use `tizenforge-x86_64-linux`. Without the
binary the project still builds, and the app shows a "binary missing" message when
you try to run a command. The binary is listed in `.gitignore`; remove that entry or
use `git add -f` if the release binary should be committed.

## Build

Requirements: JDK 17, Android SDK Platform 35 (build-tools installed), and either
Android Studio or Gradle through the included wrapper (Gradle 8.9, Android Gradle
Plugin 8.7.3, Kotlin 2.0.21). No AndroidX or third-party dependencies are used.

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open this folder in Android Studio, let Gradle sync, and Run on a physical
`arm64-v8a` device (Android 8.0+, minSdk 26). Provide the SDK location through
`ANDROID_HOME`/`ANDROID_SDK_ROOT` or a local `local.properties` containing
`sdk.dir=/path/to/Android/Sdk`. The Gradle wrapper needs a first-run network
connection to download Gradle and the Kotlin plugin.

## Use on the TV

1. Phone and TV on the same Wi-Fi/LAN (client isolation off).
2. On the TV, enable **Developer Mode** and set **Host PC IP** to the phone's Wi-Fi IP
   (the TV's developer-mode menu asks for this), then restart the TV. Developer Mode
   only takes effect after the restart.
3. Install the debug APK on the arm64 phone, open **TizenForge Host**, enter the TV IP.
4. Tap **Check TV** first, then **Set up (no root)**, then **Install APK** and pick an
   APK with the system file picker.

## Scope and limitations

- **No root on either side.** The phone does not need root because the binary executes
  from `nativeLibraryDir`. The TV side uses SDB on TCP 26101 (no root). The root setup
  path is not exposed: the CLI shells out to the system `ssh` (and `ssh-keygen` when
  generating keys), which stock Android does not ship. Root stays on a Linux desktop
  for now. `setup --no-root` does not install TizenForge Root, SSH (Root), the
  Launcher-as-Home, firewall, or other root-only tools.
- `arm64-v8a` devices only (the CLI asset is aarch64). No x86_64 emulator support.
- The TV usually accepts one SDB connection at a time; do not run a second TizenForge
  host, Samsung Remote, or other SDB client while the app is working.
- **Android local-network permission:** Android 17 (API 37)+ with `targetSdk 37+`
  requires the runtime `ACCESS_LOCAL_NETWORK` permission
  ([docs](https://developer.android.com/privacy-and-security/local-network-permission)).
  This scaffold declares it in the manifest and requests it on API 37+; it currently
  targets SDK 35, so older and current releases do not enforce it. Raise `targetSdk`
  deliberately and re-test if you bump it.
- Passing `--yes` and `--on-failure stop` to `setup` makes it non-interactive; there is
  no terminal for prompts. The CLI treats piped stdin/stdout as non-interactive.
- Only a single `.apk` is installed from the picker (no split APK selection, no
  `--build`/Nix). The SAF file is copied immediately on a worker thread to
  `cacheDir/install.apk`; the URI grant is not persisted.
- The CLI runs while the app process is alive. There is no foreground service or
  cancel button; swiping the app away/`onDestroy` kills a running CLI process.
  Rotation is handled via `configChanges` so the process survives it.
- `HOME` is app-private (`<filesDir>`), so any `~/.ssh` path the CLI uses lands in
  `<filesDir>/.ssh`; config/state/cache also live app-private and are lost when app
  data is cleared.
- The console keeps the last 200,000 characters and merges stdout/stderr; ANSI/TTY
  behavior is not available.

## Verification status

- Reference source was inspected (read-only clone at `../ref/tizenforge`, commit
  `b8f78697`, `main`): confirmed honored env vars, command flags, `EXIT_RESTART = 3`,
  and release asset names (`tizenforge-aarch64-linux`).
- XML resources/manifest and the Gradle wrapper are syntactically checked locally.
- No Gradle/Kotlin build or on-device run was performed in the worker VM (no Android
  platform 35 SDK installed, and heavy builds are kept off this host). Kotlin was
  reviewed by eye; the `ProcessBuilder`/nativeLibraryDir exec path, SAF picker flow,
  edge-to-edge insets, and Android 17 permission request still need a smoke test on a
  physical arm64 device with the real binary.

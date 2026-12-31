# libtizenforge.so placeholder

This directory must contain the TizenForge CLI binary at:

```
app/src/main/jniLibs/arm64-v8a/libtizenforge.so
```

No binary is checked in. Download the aarch64 **static** Linux release asset
(`tizenforge-aarch64-linux` from https://github.com/TizenForge/tizenforge/releases),
create `arm64-v8a/` here, and copy it in under the name `libtizenforge.so`:

```sh
mkdir -p app/src/main/jniLibs/arm64-v8a
cp /path/to/tizenforge-aarch64-linux app/src/main/jniLibs/arm64-v8a/libtizenforge.so
```

The `.so` suffix is only the Android packaging convention for executable native
files. The file itself is the CLI ELF, not a shared library. Do not use the
x86_64 release asset. Android extracts it into `applicationInfo.nativeLibraryDir`,
which is the only path the app executes.

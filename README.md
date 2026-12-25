# PocketIDE

A native Android code editor and pocket IDE. Kotlin, Jetpack Compose, Sora Editor.

PocketIDE runs code fully on-device, with no external tools required:

- **Python** (Chaquopy / CPython 3.12)
- **JavaScript** (Mozilla Rhino)
- **Lua** (LuaJ)
- **SQLite / SQL** (Android SQLite, plus a SQL workspace with schema, grid, timing and history)
- **Java** (Eclipse ECJ compiler + D8 + `DexClassLoader`)

It also includes a multi-tab terminal (Termux terminal-emulator/view), an editor
with lint, structure view, completions, search and replace, project templates,
import/export, themes and keyboard shortcuts. Each language engine runs in its
own isolated app process, so Stop can reliably terminate even an infinite loop.

## Build

    ./gradlew assembleDebug

Needs JDK 17, Android SDK 35 and Python 3 on the build machine (for Chaquopy).
Runs on Android 7.0 and up on 64-bit devices (`arm64-v8a` and `x86_64`; the
embedded CPython runtime does not support 32-bit ABIs).

Unit tests:

    ./gradlew testDebugUnitTest

## License

MIT. See LICENSE and THIRD_PARTY_NOTICES.md.

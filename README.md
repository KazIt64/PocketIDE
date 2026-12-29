# PocketIDE

A native Android code editor and pocket IDE built with Kotlin, Jetpack Compose, Material 3, and Sora Editor.

## Features

### Built-in Offline Run Engines (no download required)
Each language engine runs in its own isolated Android process so **Stop** reliably kills even an infinite loop:
- **Python 3.12** (Chaquopy / CPython)
- **JavaScript** (Mozilla Rhino)
- **Lua** (LuaJ)
- **SQLite / SQL** (Android SQLite + SQL Workspace with schema tree, result grid, timing, and history)
- **Java** (Eclipse ECJ + D8 + `DexClassLoader`, multi-file & Maven layouts, compiler errors in Problems)

### Optional Offline Linux Runtime & Opt-in Online Runner
- **Alpine Linux runtime (`proot`, on-demand):** Download Alpine Linux in **Settings → Runtimes** and add **C / C++**, **Rust**, **Go**, or **PHP** toolchains offline.
- **Opt-in Online Runner (off by default):** Run extra languages (including Kotlin and C#) on a Judge0-compatible HTTPS server only after explicit user consent.

### Live Preview & Live Server
- Embedded local HTTP/1.1 + WebSocket server (`127.0.0.1:8080`, configurable port) serving live unsaved buffers over the workspace mirror with MIME types, byte-range requests, ETag/304, directory listing, 404 page, and optional SPA fallback.
- **Live reload & CSS hot-swap** without full page reload, plus an in-app **Console & Error Overlay** (`console.*`, runtime errors with tap-to-jump to file/line, unhandled rejections, failed `fetch`/XHR, and JS eval).
- **Sandboxed Preview Browser** (the only WebView in the app): address bar, back/forward/refresh/hard refresh, responsive device presets + rotate, pinch zoom, View Source, Open in external browser, no `addJavascriptInterface`, no `file://` access, and WebView data cleared on Stop.
- Foreground `PreviewService` notification with Open/Stop actions and opt-in **Share on Wi-Fi** (LAN URL + QR code, off by default).
- Side-by-side split view on tablets and landscape screens.

### Native Swing Form Designer & Converter
- Visual Compose designer for all 12 standard Swing components (`JLabel`, `JButton`, `JTextField`, `JPasswordField`, `JTextArea`, `JCheckBox`, `JRadioButton`, `JComboBox`, `JList`, `JSlider`, `JProgressBar`, `JPanel`) with drag/resize alignment snap guides, undo/redo, properties inspector, and declarative actions.
- Native interactive Preview mode (no WebView) + dependency-free Swing `.java` code generator and `.java` → `.form.json` importer.

### Editor & Project Tools
- Sora Editor with 18+ languages, live lint + Problems panel, Structure outline, completions/snippets, native code formatter, Find/Replace across project, Quick Open, Search Everywhere, 19 project templates, ZIP import/export, multi-tab Termux terminal, Darcula & IntelliJ Light themes, hardware keyboard shortcuts, and in-app updates.

## Privacy
No accounts, no ads, no analytics, and no telemetry. See [PRIVACY.md](PRIVACY.md) for details on the local workspace mirror, optional Linux downloads, opt-in online runner, and opt-in Wi-Fi sharing.

## Requirements & Build
- **Devices:** Android 7.0+ (API 24+) on 64-bit devices (`arm64-v8a`, `x86_64`), with 16 KB page-aligned native libraries for Android 15+. *(32-bit ABIs are unsupported due to embedded CPython 3.12.)*
- **Build prerequisites:** JDK 17, Android SDK 35, Python 3 (for Chaquopy).

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

## License
MIT. See `LICENSE` and `THIRD_PARTY_NOTICES.md`.

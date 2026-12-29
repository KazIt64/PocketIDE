<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_pocket_logo.png" alt="PocketIDE Logo" width="120" />

# PocketIDE

**Code, run, preview, and design apps right on your Android phone or tablet — offline.**

[![Latest Release](https://img.shields.io/github/v/release/KazIt64/PocketIDE?style=for-the-badge&logo=android&label=Download%20APK&color=3A6BFF)](https://github.com/KazIt64/PocketIDE/releases/latest)
[![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B%20(64--bit)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/KazIt64/PocketIDE/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue?style=for-the-badge)](LICENSE)

*Native Kotlin + Jetpack Compose IDE · Offline Python, Java, JS, Lua & SQL · Optional Alpine Linux · Live Web Server · Java Swing GUI Designer*

</div>

---

## Screenshots

<div align="center">

| Inline Terminal Input | Live Preview & Console | Java Swing Designer | Offline & Linux Runtimes |
| :---: | :---: | :---: | :---: |
| <img src="assets/screenshots/inline-terminal.png" alt="Inline Terminal Input" width="210" /> | <img src="assets/screenshots/live-preview.png" alt="Live Preview and DevTools Console" width="210" /> | <img src="assets/screenshots/swing-designer.png" alt="Visual Java Swing GUI Designer" width="210" /> | <img src="assets/screenshots/runtimes.png" alt="Offline and Optional Alpine Linux Runtimes" width="210" /> |

</div>

---

## Why PocketIDE?

PocketIDE turns your Android device into a real, fast, desktop-grade pocket IDE. Write code with syntax highlighting, run real compilers and interpreters offline, type directly into an interactive console, preview websites with live reload, and visually build Java Swing desktop apps — all in one lightweight native app.

- **Works right out of the box** — Run **Python 3.12**, **Java**, **JavaScript**, **Lua**, and **SQLite** immediately with zero extra downloads and zero internet.
- **No accounts, no code tracking, no editor banner ads** — Your files stay on your device, and coding stays 100% distraction-free.
- **Built for phones, tablets & foldables** — Adapts from compact phone sheets to side-by-side split views with full hardware keyboard shortcuts.

---

## Key Features

### ⚡ Run Real Languages Offline
Every language engine runs in its own isolated Android process, so tapping **Stop** cleanly kills even an infinite loop without freezing the app.

| Mode | Languages | How It Runs |
|---|---|---|
| **Built-in (Offline)** | **Python 3.12**, **Java**, **JavaScript**, **Lua**, **SQLite / SQL** | Ready immediately on-device — no download or internet needed |
| **Optional Linux (Offline)** | **C / C++**, **Rust**, **Go**, **PHP** | On-demand Alpine Linux (`proot`) in **Settings → Runtimes** |
| **Online Runner (Opt-in)** | **C, C++, Rust, Go, PHP, Kotlin, C# & more** | Off by default — runs over HTTPS only after you confirm |

### 💬 Inline Interactive Terminal Input
- Type input **directly inside the Output console** right after your program's prompt (just like a real desktop terminal — no separate stdin box or Send button).
- Works across all interactive languages: Python `input()`, Java `Scanner`, JavaScript `prompt()`/`readline()`, Lua `io.read()`, and Linux C/C++/Rust/Go/PHP programs.
- Includes ANSI colors, line-wrap toggle, multi-line paste, and a full **multi-tab Linux Terminal**.

### 🌐 Live Preview & Local Web Server
- Built-in local **HTTP/1.1 + WebSocket server** (`localhost:8080`, customizable port) that serves your live edits — even before you hit Save.
- **Instant CSS hot-swap** and automatic reload on HTML/JS changes.
- **In-app DevTools Console & Error Overlay** — captures `console.log`/`warn`/`error`, runtime errors (tap any error to jump straight to the file and line), failed `fetch`/XHR requests, and lets you evaluate JS live.
- **Responsive Device Presets & Rotate** — test phone, tablet, and desktop layouts side-by-side, inspect **View Source**, or open in an external browser.
- **Share on Wi-Fi (QR Code)** — preview your site live on another phone or laptop on the same Wi-Fi network (off by default, read-only, stops automatically).

### 🎨 Visual Java Swing GUI Designer & Converter
- Drag-and-drop **all 12 Java Swing components** (`JLabel`, `JButton`, `JTextField`, `JPasswordField`, `JTextArea`, `JCheckBox`, `JRadioButton`, `JComboBox`, `JList`, `JSlider`, `JProgressBar`, `JPanel`) with snap alignment guides, zoom, undo/redo, properties, and declarative actions.
- **Interactive Native Preview** — tap buttons, type into fields, and trigger `JOptionPane` dialogs right on Android.
- **Standard Desktop Java Export & Import** — generates clean, dependency-free `.java` code you can compile and run on PC (`javac Main.java && java Main`), and imports existing Swing `.java` files into the visual designer.

### 🛠️ Full Mobile IDE Toolkit
- **Sora Code Editor** with 18+ languages, live lint diagnostics, Problems panel, Structure outline, inline suggestions/snippets, and native code formatting.
- **SQL Workspace** with schema tree, result table grid, query timing, and history.
- **19 Starter Project Templates**, real folder sync (SAF), project-wide Find & Replace, Quick Open, Search Everywhere, and ZIP import/export.
- **Darcula & IntelliJ Light** themes, customizable coding key bar, hardware keyboard shortcuts, and signed in-app GitHub updates.

---

## Download & Install

1. Open the [**Latest Release**](https://github.com/KazIt64/PocketIDE/releases/latest) page and download the `.apk` file.
2. Open the APK on your Android device (allow *"Install unknown apps"* if prompted).
3. Future updates can be checked and installed directly inside **Settings → Updates**.

**Requirements:** Android **7.0+ (API 24+)** on 64-bit devices (`arm64-v8a` / `x86_64`), with 16 KB page-aligned native libraries for Android 15+.

---

## Privacy & Ads

Your source code, projects, and terminal sessions **never leave your device** unless you explicitly enable the opt-in Online Runner. Coding in the editor is always ad-free; PocketIDE uses Google AdMob strictly for an update-download interstitial and an optional 24-hour Rewarded Pass (unlocking Swing `.java` export and Wi-Fi QR sharing). See [PRIVACY.md](PRIVACY.md) for full details.

---

## Build from Source

Prerequisites: **JDK 17**, **Android SDK 35**, and **Python 3** (for Chaquopy).

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

## License

MIT. See [LICENSE](LICENSE) and [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

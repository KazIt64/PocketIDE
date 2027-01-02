# PocketIDE Privacy Policy

PocketIDE is designed to keep your code private and on your device.

- **No accounts, no ads, and no telemetry.** PocketIDE contains no ad SDKs, no trackers, and no analytics; your source files, projects, and terminal sessions stay strictly on your device.
- **Local workspace mirror:** When you open a project folder via Android's folder picker (SAF), PocketIDE keeps a private copy inside app storage (`noBackupFilesDir`, excluded from Android Auto Backup) so offline compilers, runtimes, and Live Preview can access standard file paths, and syncs edits back to your chosen folder.
- **Built-in engines run 100% offline:** Python, JavaScript, Lua, SQLite, Java, the Terminal, Markdown preview, and the Swing Form Designer never require network access.
- **Optional Linux runtime downloads:** Only if you tap **Download Linux runtime** or install a language toolchain in **Settings → Runtimes**, PocketIDE downloads official Alpine Linux rootfs/packages over HTTPS (with SHA-256 verification for the base archive).
- **Opt-in Online Runner (off by default):** Disabled unless you explicitly turn it on and confirm the consent dialog. When enabled and you press **Run** on an online-mapped file, only that file's source code, run arguments, and language ID are sent over HTTPS (TLS only) to the configured server (default `https://ce.judge0.com`). Any optional API key you enter is stored locally on your device and cleared automatically if you change the server host.
- **Opt-in Wi-Fi Preview Sharing (off by default):** Live Preview binds only to `127.0.0.1` (your device) by default. Only if you explicitly turn on **Share on local Wi-Fi** does it bind your local Wi-Fi network so another device on the same network can view the preview read-only. Stopping preview immediately stops the server and clears WebView cookies, storage, and cache.
- **In-app update checks:** Checks GitHub Releases (`KazIt64/PocketIDE`) over HTTPS to see if a newer signed APK is available.

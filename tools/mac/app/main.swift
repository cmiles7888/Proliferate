// Proliferate macOS native host (AppKit + WKWebView, zero Chrome/Chromium).
// Original Proliferate by Smiles; Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import AppKit

let launchOptions = LaunchOptions.parse(CommandLine.arguments)
let app = NSApplication.shared
app.setActivationPolicy(.regular)
let delegate = AppDelegate(options: launchOptions)
app.delegate = delegate
app.run()

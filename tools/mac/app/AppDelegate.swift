// Proliferate macOS native host: application delegate, menu bar, Dock reopen, deep links, graceful shutdown.
// Original Proliferate by Smiles; Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import AppKit
import Foundation
import UserNotifications

final class AppDelegate: NSObject, NSApplicationDelegate, UNUserNotificationCenterDelegate {
    private let options: LaunchOptions
    private let windowController: WebWindowController
    private var backend: BackendProcess?
    private var terminating = false

    init(options: LaunchOptions) {
        self.options = options
        self.windowController = WebWindowController(devTools: options.devTools)
        super.init()
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        buildMainMenu()

        if Bundle.main.bundleURL.pathExtension == "app" {
            UNUserNotificationCenter.current().delegate = self
        }

        if let join = options.joinAddress, let fragment = JoinLinkParser.fragment(for: join) {
            windowController.navigateToFragment(fragment)
        }

        windowController.showWindow(nil)
        windowController.bringToFront()

        if let externalURL = options.externalURL {
            windowController.loadApp(url: externalURL)
            return
        }

        windowController.setLoadingStatus("Starting Proliferate…\nThe first launch copies and loads the card database.")
        let proc = BackendProcess()
        proc.onReady = { [weak self] url in
            self?.windowController.loadApp(url: url)
        }
        proc.onError = { [weak self] message, logsDir in
            self?.windowController.showStartupError(message, logsDir: logsDir)
        }
        proc.onTerminated = { [weak self] _ in
            guard let self, !self.terminating else { return }
            self.terminating = true
            NSApp.terminate(nil)
        }
        self.backend = proc
        proc.start(joinAddress: options.joinAddress)
    }

    func application(_ application: NSApplication, open urls: [URL]) {
        for url in urls {
            if let fragment = JoinLinkParser.fragment(for: url.absoluteString) {
                windowController.navigateToFragment(fragment)
                return
            }
        }
        windowController.bringToFront()
    }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows flag: Bool) -> Bool {
        windowController.focusActiveGameIfRunning()
        return true
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        return true
    }

    func applicationShouldTerminate(_ sender: NSApplication) -> NSApplication.TerminateReply {
        if terminating {
            return .terminateNow
        }
        guard let backend else {
            terminating = true
            return .terminateNow
        }
        terminating = true
        backend.stopGracefully {
            NSApp.reply(toApplicationShouldTerminate: true)
        }
        return .terminateLater
    }

    // MARK: - UNUserNotificationCenterDelegate

    func userNotificationCenter(_ center: UNUserNotificationCenter,
                                didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        windowController.bringToFront()
        completionHandler()
    }

    // MARK: - Native Menu Bar (required for Cmd+C / Cmd+V / Cmd+A / Cmd+Z in WKWebView)

    private func buildMainMenu() {
        let mainMenu = NSMenu()

        // App menu
        let appMenuItem = NSMenuItem()
        let appMenu = NSMenu(title: "Proliferate")
        appMenu.addItem(withTitle: "About Proliferate", action: #selector(openAbout), keyEquivalent: "")
        appMenu.addItem(.separator())
        appMenu.addItem(withTitle: "Settings…", action: #selector(openSettings), keyEquivalent: ",")
        appMenu.addItem(.separator())
        appMenu.addItem(withTitle: "Hide Proliferate", action: #selector(NSApplication.hide(_:)), keyEquivalent: "h")
        let hideOthers = appMenu.addItem(withTitle: "Hide Others", action: #selector(NSApplication.hideOtherApplications(_:)), keyEquivalent: "h")
        hideOthers.keyEquivalentModifierMask = [.command, .option]
        appMenu.addItem(withTitle: "Show All", action: #selector(NSApplication.unhideAllApplications(_:)), keyEquivalent: "")
        appMenu.addItem(.separator())
        appMenu.addItem(withTitle: "Quit Proliferate", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q")
        appMenuItem.submenu = appMenu
        mainMenu.addItem(appMenuItem)

        // Edit menu
        let editMenuItem = NSMenuItem()
        let editMenu = NSMenu(title: "Edit")
        editMenu.addItem(withTitle: "Undo", action: Selector(("undo:")), keyEquivalent: "z")
        editMenu.addItem(withTitle: "Redo", action: Selector(("redo:")), keyEquivalent: "Z")
        editMenu.addItem(.separator())
        editMenu.addItem(withTitle: "Cut", action: #selector(NSText.cut(_:)), keyEquivalent: "x")
        editMenu.addItem(withTitle: "Copy", action: #selector(NSText.copy(_:)), keyEquivalent: "c")
        editMenu.addItem(withTitle: "Paste", action: #selector(NSText.paste(_:)), keyEquivalent: "v")
        editMenu.addItem(withTitle: "Select All", action: #selector(NSText.selectAll(_:)), keyEquivalent: "a")
        editMenuItem.submenu = editMenu
        mainMenu.addItem(editMenuItem)

        // View menu
        let viewMenuItem = NSMenuItem()
        let viewMenu = NSMenu(title: "View")
        viewMenu.addItem(withTitle: "Reload", action: #selector(reloadPage), keyEquivalent: "r")
        viewMenu.addItem(.separator())
        viewMenu.addItem(withTitle: "Actual Size", action: #selector(resetZoom), keyEquivalent: "0")
        viewMenu.addItem(withTitle: "Zoom In", action: #selector(zoomIn), keyEquivalent: "+")
        viewMenu.addItem(withTitle: "Zoom Out", action: #selector(zoomOut), keyEquivalent: "-")
        viewMenu.addItem(.separator())
        let fullScreen = viewMenu.addItem(withTitle: "Toggle Full Screen", action: #selector(NSWindow.toggleFullScreen(_:)), keyEquivalent: "f")
        fullScreen.keyEquivalentModifierMask = [.command, .control]
        viewMenu.addItem(.separator())
        viewMenu.addItem(withTitle: "Open Log Folder", action: #selector(openLogsFolder), keyEquivalent: "")
        viewMenuItem.submenu = viewMenu
        mainMenu.addItem(viewMenuItem)

        // Window menu
        let windowMenuItem = NSMenuItem()
        let windowMenu = NSMenu(title: "Window")
        windowMenu.addItem(withTitle: "Minimize", action: #selector(NSWindow.performMiniaturize(_:)), keyEquivalent: "m")
        windowMenu.addItem(withTitle: "Zoom", action: #selector(NSWindow.performZoom(_:)), keyEquivalent: "")
        windowMenu.addItem(withTitle: "Close", action: #selector(NSWindow.performClose(_:)), keyEquivalent: "w")
        windowMenu.addItem(.separator())
        windowMenu.addItem(withTitle: "Bring All to Front", action: #selector(NSApplication.arrangeInFront(_:)), keyEquivalent: "")
        windowMenuItem.submenu = windowMenu
        mainMenu.addItem(windowMenuItem)

        NSApp.mainMenu = mainMenu
        NSApp.windowsMenu = windowMenu
    }

    @objc private func openAbout() {
        windowController.navigateToFragment("#/about")
    }

    @objc private func openSettings() {
        windowController.navigateToFragment("#/settings")
    }

    @objc private func reloadPage() {
        windowController.reloadPage()
    }

    @objc private func resetZoom() {
        windowController.resetZoom()
    }

    @objc private func zoomIn() {
        windowController.zoomIn()
    }

    @objc private func zoomOut() {
        windowController.zoomOut()
    }

    @objc private func openLogsFolder() {
        let dir = backend?.logsDirURL ?? {
            let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
                ?? URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent("Library/Application Support", isDirectory: true)
            return appSupport.appendingPathComponent("Proliferate/logs", isDirectory: true)
        }()
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        NSWorkspace.shared.open(dir)
    }
}

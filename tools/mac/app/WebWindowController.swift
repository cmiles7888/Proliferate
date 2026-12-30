// Proliferate macOS native host: WKWebView window controller, downloads, file picker, secondary windows, notifications.
// Original Proliferate by Smiles; Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import AppKit
import Foundation
import UserNotifications
import WebKit

final class WebWindowController: NSWindowController, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
    let webView: WKWebView
    private let splashView = SplashView(frame: .zero)
    private var titleObservation: NSKeyValueObservation?
    private var currentBaseURL: URL?
    private var secondaryWindows: [NSWindowController] = []
    private var activeDownloads: [AnyObject] = []
    private var isMainLoaded = false
    private var pendingFragment: String?
    private let devToolsEnabled: Bool

    init(devTools: Bool) {
        self.devToolsEnabled = devTools

        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        config.mediaTypesRequiringUserActionForPlayback = []
        config.preferences.javaScriptCanOpenWindowsAutomatically = true
        if devTools {
            config.preferences.setValue(true, forKey: "developerExtrasEnabled")
        }

        let userContent = WKUserContentController()
        config.userContentController = userContent

        let webView = WKWebView(frame: .zero, configuration: config)
        webView.setValue(false, forKey: "drawsBackground")
        if #available(macOS 13.3, *) {
            webView.isInspectable = devTools
        }
        self.webView = webView

        let window = NSWindow(
            contentRect: NSRect(x: 0, y: 0, width: 1440, height: 900),
            styleMask: [.titled, .closable, .miniaturizable, .resizable],
            backing: .buffered,
            defer: false
        )
        window.title = "Proliferate"
        window.minSize = NSSize(width: 900, height: 640)
        window.appearance = NSAppearance(named: .darkAqua)
        window.backgroundColor = SplashView.backgroundColor
        window.isReleasedWhenClosed = false
        window.center()
        window.setFrameAutosaveName("ProliferateMainWindow")

        super.init(window: window)

        userContent.add(self, name: "proliferateNotify")
        if Bundle.main.bundleURL.pathExtension == "app" {
            userContent.addUserScript(Self.notificationBridgeScript())
        }

        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.translatesAutoresizingMaskIntoConstraints = false
        webView.isHidden = true

        splashView.translatesAutoresizingMaskIntoConstraints = false

        let container = NSView(frame: window.contentRect(forFrameRect: window.frame))
        container.wantsLayer = true
        container.layer?.backgroundColor = SplashView.backgroundColor.cgColor
        container.addSubview(webView)
        container.addSubview(splashView)
        window.contentView = container

        NSLayoutConstraint.activate([
            webView.leadingAnchor.constraint(equalTo: container.leadingAnchor),
            webView.trailingAnchor.constraint(equalTo: container.trailingAnchor),
            webView.topAnchor.constraint(equalTo: container.topAnchor),
            webView.bottomAnchor.constraint(equalTo: container.bottomAnchor),

            splashView.leadingAnchor.constraint(equalTo: container.leadingAnchor),
            splashView.trailingAnchor.constraint(equalTo: container.trailingAnchor),
            splashView.topAnchor.constraint(equalTo: container.topAnchor),
            splashView.bottomAnchor.constraint(equalTo: container.bottomAnchor)
        ])

        titleObservation = webView.observe(\.title, options: [.new]) { [weak self] wv, _ in
            guard let self else { return }
            let t = (wv.title ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            DispatchQueue.main.async {
                self.window?.title = t.isEmpty ? "Proliferate" : t
            }
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    deinit {
        titleObservation?.invalidate()
        webView.configuration.userContentController.removeScriptMessageHandler(forName: "proliferateNotify")
    }

    func setLoadingStatus(_ text: String) {
        splashView.isHidden = false
        splashView.setStatus(text)
    }

    func showStartupError(_ message: String, logsDir: URL?) {
        webView.isHidden = true
        splashView.isHidden = false
        splashView.showError(message, logsDir: logsDir)
        showWindow(nil)
        window?.makeKeyAndOrderFront(nil)
        NSApp.activate(ignoringOtherApps: true)
    }

    func loadApp(url: URL) {
        currentBaseURL = url
        var target = url
        if let pending = pendingFragment {
            pendingFragment = nil
            if let combined = URL(string: stripFragment(url).absoluteString + pending) {
                target = combined
            }
        }
        isMainLoaded = false
        let request = URLRequest(url: target, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 60)
        webView.load(request)
    }

    func navigateToFragment(_ fragment: String) {
        bringToFront()
        if !isMainLoaded {
            pendingFragment = fragment
            return
        }
        let encoded = Self.jsStringLiteral(fragment)
        webView.evaluateJavaScript("location.hash = \(encoded);", completionHandler: nil)
    }

    func bringToFront() {
        guard let window else { return }
        if window.isMiniaturized {
            window.deminiaturize(nil)
        }
        window.makeKeyAndOrderFront(nil)
        NSApp.activate(ignoringOtherApps: true)
    }

    func reloadPage() {
        if webView.url != nil {
            webView.reload()
        } else if let url = currentBaseURL {
            loadApp(url: url)
        }
    }

    func zoomIn() {
        webView.pageZoom = min(2.0, webView.pageZoom + 0.1)
    }

    func zoomOut() {
        webView.pageZoom = max(0.6, webView.pageZoom - 0.1)
    }

    func resetZoom() {
        webView.pageZoom = 1.0
    }

    /// On Dock click while already open: bring window forward and jump to running game if not already on #/game.
    func focusActiveGameIfRunning() {
        bringToFront()
        guard isMainLoaded, let base = currentBaseURL,
              var comps = URLComponents(url: base, resolvingAgainstBaseURL: false) else {
            return
        }
        comps.path = "/api/game/status"
        comps.fragment = nil
        comps.query = nil
        guard let statusURL = comps.url else { return }

        var req = URLRequest(url: statusURL)
        req.timeoutInterval = 2.0
        URLSession.shared.dataTask(with: req) { [weak self] data, _, _ in
            guard let self, let data,
                  let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  (obj["running"] as? Bool) == true else {
                return
            }
            DispatchQueue.main.async {
                self.webView.evaluateJavaScript("location.hash") { val, _ in
                    let hash = (val as? String) ?? ""
                    if !hash.hasPrefix("#/game") {
                        self.webView.evaluateJavaScript("location.hash = '#/game';", completionHandler: nil)
                    }
                }
            }
        }.resume()
    }

    // MARK: - Local / external URL classification

    private func isLocalAppURL(_ url: URL) -> Bool {
        let scheme = (url.scheme ?? "").lowercased()
        if scheme == "about" || scheme == "blob" || scheme == "data" {
            return true
        }
        guard scheme == "http" || scheme == "https" else { return false }
        let host = (url.host ?? "").lowercased()
        guard host == "127.0.0.1" || host == "localhost" else { return false }
        if let basePort = currentBaseURL?.port, let port = url.port {
            return port == basePort
        }
        return true
    }

    private func openExternally(_ url: URL) {
        let scheme = (url.scheme ?? "").lowercased()
        guard scheme == "http" || scheme == "https" || scheme == "mailto" else { return }
        NSWorkspace.shared.open(url)
    }

    private func stripFragment(_ url: URL) -> URL {
        guard var comps = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return url }
        comps.fragment = nil
        return comps.url ?? url
    }

    // MARK: - WKNavigationDelegate

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        isMainLoaded = true
        splashView.isHidden = true
        webView.isHidden = false
        if let pending = pendingFragment {
            pendingFragment = nil
            navigateToFragment(pending)
        }
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        let nsErr = error as NSError
        if nsErr.domain == NSURLErrorDomain && nsErr.code == NSURLErrorCancelled { return }
        // Ignore WKErrorFrameLoadInterruptedByPolicyChange (e.g. download or external redirect).
        if nsErr.domain == "WebKitErrorDomain" && nsErr.code == 102 { return }
        if !isMainLoaded {
            splashView.setStatus("Waiting for Proliferate… (\(error.localizedDescription))")
            DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) { [weak self] in
                guard let self, !self.isMainLoaded, let url = self.currentBaseURL else { return }
                self.loadApp(url: url)
            }
        }
    }

    func webView(_ webView: WKWebView,
                 decidePolicyFor navigationAction: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        if #available(macOS 11.3, *), navigationAction.shouldPerformDownload {
            decisionHandler(.download)
            return
        }
        guard let url = navigationAction.request.url else {
            decisionHandler(.allow)
            return
        }
        if let fragment = JoinLinkParser.fragment(for: url.absoluteString) {
            navigateToFragment(fragment)
            decisionHandler(.cancel)
            return
        }
        if navigationAction.targetFrame?.isMainFrame == true && !isLocalAppURL(url) {
            openExternally(url)
            decisionHandler(.cancel)
            return
        }
        decisionHandler(.allow)
    }

    func webView(_ webView: WKWebView,
                 decidePolicyFor navigationResponse: WKNavigationResponse,
                 decisionHandler: @escaping (WKNavigationResponsePolicy) -> Void) {
        if #available(macOS 11.3, *) {
            if let http = navigationResponse.response as? HTTPURLResponse,
               let disp = http.value(forHTTPHeaderField: "Content-Disposition"),
               disp.lowercased().contains("attachment") {
                decisionHandler(.download)
                return
            }
            if !navigationResponse.canShowMIMEType {
                decisionHandler(.download)
                return
            }
        }
        decisionHandler(.allow)
    }

    @available(macOS 11.3, *)
    func webView(_ webView: WKWebView, navigationAction: WKNavigationAction, didBecome download: WKDownload) {
        attachDownload(download)
    }

    @available(macOS 11.3, *)
    func webView(_ webView: WKWebView, navigationResponse: WKNavigationResponse, didBecome download: WKDownload) {
        attachDownload(download)
    }

    @available(macOS 11.3, *)
    private func attachDownload(_ download: WKDownload) {
        let handler = DownloadHandler(parentWindow: window) { [weak self] done in
            self?.activeDownloads.removeAll { $0 === done }
        }
        activeDownloads.append(handler)
        download.delegate = handler
    }

    // MARK: - WKUIDelegate

    func webView(_ webView: WKWebView,
                 createWebViewWith configuration: WKWebViewConfiguration,
                 for navigationAction: WKNavigationAction,
                 windowFeatures: WKWindowFeatures) -> WKWebView? {
        guard let url = navigationAction.request.url else { return nil }
        if isLocalAppURL(url) {
            openSecondaryWindow(url: url, configuration: configuration)
        } else {
            openExternally(url)
        }
        return nil
    }

    private func openSecondaryWindow(url: URL, configuration: WKWebViewConfiguration) {
        configuration.mediaTypesRequiringUserActionForPlayback = []
        let childWebView = WKWebView(frame: .zero, configuration: configuration)
        if #available(macOS 13.3, *) {
            childWebView.isInspectable = devToolsEnabled
        }
        let win = NSWindow(
            contentRect: NSRect(x: 0, y: 0, width: 1180, height: 820),
            styleMask: [.titled, .closable, .miniaturizable, .resizable],
            backing: .buffered,
            defer: false
        )
        win.title = "Proliferate"
        win.appearance = NSAppearance(named: .darkAqua)
        win.backgroundColor = SplashView.backgroundColor
        win.contentView = childWebView
        win.center()

        let controller = SecondaryWindowController(window: win, webView: childWebView, baseURL: currentBaseURL) { [weak self] closing in
            self?.secondaryWindows.removeAll { $0 === closing }
        }
        secondaryWindows.append(controller)
        childWebView.load(URLRequest(url: url))
        controller.showWindow(nil)
    }

    func webView(_ webView: WKWebView,
                 runOpenPanelWith parameters: WKOpenPanelParameters,
                 initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping ([URL]?) -> Void) {
        let panel = NSOpenPanel()
        panel.canChooseFiles = true
        panel.canChooseDirectories = parameters.allowsDirectories
        panel.allowsMultipleSelection = parameters.allowsMultipleSelection
        if let win = window {
            panel.beginSheetModal(for: win) { response in
                completionHandler(response == .OK ? panel.urls : nil)
            }
        } else {
            completionHandler(panel.runModal() == .OK ? panel.urls : nil)
        }
    }

    func webView(_ webView: WKWebView,
                 runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping () -> Void) {
        let alert = NSAlert()
        alert.messageText = "Proliferate"
        alert.informativeText = message
        alert.addButton(withTitle: "OK")
        if let win = window {
            alert.beginSheetModal(for: win) { _ in completionHandler() }
        } else {
            alert.runModal()
            completionHandler()
        }
    }

    func webView(_ webView: WKWebView,
                 runJavaScriptConfirmPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping (Bool) -> Void) {
        let alert = NSAlert()
        alert.messageText = "Proliferate"
        alert.informativeText = message
        alert.addButton(withTitle: "OK")
        alert.addButton(withTitle: "Cancel")
        if let win = window {
            alert.beginSheetModal(for: win) { resp in
                completionHandler(resp == .alertFirstButtonReturn)
            }
        } else {
            completionHandler(alert.runModal() == .alertFirstButtonReturn)
        }
    }

    func webView(_ webView: WKWebView,
                 runJavaScriptTextInputPanelWithPrompt prompt: String,
                 defaultText: String?,
                 initiatedByFrame frame: WKFrameInfo,
                 completionHandler: @escaping (String?) -> Void) {
        let alert = NSAlert()
        alert.messageText = prompt
        alert.addButton(withTitle: "OK")
        alert.addButton(withTitle: "Cancel")
        let input = NSTextField(frame: NSRect(x: 0, y: 0, width: 320, height: 24))
        input.stringValue = defaultText ?? ""
        alert.accessoryView = input
        if let win = window {
            alert.beginSheetModal(for: win) { resp in
                completionHandler(resp == .alertFirstButtonReturn ? input.stringValue : nil)
            }
        } else {
            completionHandler(alert.runModal() == .alertFirstButtonReturn ? input.stringValue : nil)
        }
    }

    // MARK: - Native macOS Notification Bridge (for common/awaynote.js)

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard message.name == "proliferateNotify",
              Bundle.main.bundleURL.pathExtension == "app",
              let body = message.body as? [String: Any],
              let action = body["action"] as? String else {
            return
        }
        let center = UNUserNotificationCenter.current()
        if action == "request" {
            let reqId = body["id"] as? Int ?? 0
            center.requestAuthorization(options: [.alert, .badge]) { [weak self] granted, _ in
                let perm = granted ? "granted" : "denied"
                DispatchQueue.main.async {
                    self?.webView.evaluateJavaScript("window.__proliferateNotifyResolve && window.__proliferateNotifyResolve(\(reqId), '\(perm)');", completionHandler: nil)
                }
            }
        } else if action == "show" {
            let title = (body["title"] as? String) ?? "Proliferate"
            let text = (body["body"] as? String) ?? ""
            let tag = (body["tag"] as? String) ?? UUID().uuidString
            let content = UNMutableNotificationContent()
            content.title = title
            content.body = text
            let request = UNNotificationRequest(identifier: tag, content: content, trigger: nil)
            center.add(request, withCompletionHandler: nil)
        } else if action == "close" {
            if let tag = body["tag"] as? String {
                center.removeDeliveredNotifications(withIdentifiers: [tag])
            }
        }
    }

    private static func notificationBridgeScript() -> WKUserScript {
        let js = """
        (function() {
          if (typeof window.Notification === 'function') return;
          var perm = 'default', nextId = 1, pending = {};
          window.__proliferateNotifyResolve = function(id, p) {
            perm = p;
            var cb = pending[id];
            delete pending[id];
            if (cb) cb(p);
          };
          function MacNotification(title, opts) {
            opts = opts || {};
            this.tag = opts.tag || ('n-' + Date.now());
            try {
              window.webkit.messageHandlers.proliferateNotify.postMessage({
                action: 'show', title: String(title || 'Proliferate'), body: String(opts.body || ''), tag: this.tag
              });
            } catch (e) {}
          }
          MacNotification.prototype.close = function() {
            try {
              window.webkit.messageHandlers.proliferateNotify.postMessage({ action: 'close', tag: this.tag });
            } catch (e) {}
          };
          Object.defineProperty(MacNotification, 'permission', { get: function() { return perm; } });
          MacNotification.requestPermission = function(cb) {
            return new Promise(function(resolve) {
              var id = nextId++;
              pending[id] = function(p) { if (typeof cb === 'function') try { cb(p); } catch (e) {} resolve(p); };
              try {
                window.webkit.messageHandlers.proliferateNotify.postMessage({ action: 'request', id: id });
              } catch (e) {
                pending[id]('denied');
              }
            });
          };
          window.Notification = MacNotification;
        })();
        """
        return WKUserScript(source: js, injectionTime: .atDocumentStart, forMainFrameOnly: true)
    }

    private static func jsStringLiteral(_ s: String) -> String {
        guard let data = try? JSONSerialization.data(withJSONObject: [s]),
              let arr = String(data: data, encoding: .utf8),
              arr.count >= 2 else {
            return "''"
        }
        return String(arr.dropFirst().dropLast())
    }
}

// MARK: - Secondary local window (e.g. Deck Lab Full Report)

private final class SecondaryWindowController: NSWindowController, NSWindowDelegate, WKNavigationDelegate {
    private let baseURL: URL?
    private let onClose: (SecondaryWindowController) -> Void

    init(window: NSWindow, webView: WKWebView, baseURL: URL?, onClose: @escaping (SecondaryWindowController) -> Void) {
        self.baseURL = baseURL
        self.onClose = onClose
        super.init(window: window)
        window.delegate = self
        webView.navigationDelegate = self
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func windowWillClose(_ notification: Notification) {
        onClose(self)
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        let t = (webView.title ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if !t.isEmpty {
            window?.title = t
        }
    }

    func webView(_ webView: WKWebView,
                 decidePolicyFor navigationAction: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = navigationAction.request.url else {
            decisionHandler(.allow)
            return
        }
        let host = (url.host ?? "").lowercased()
        let isLocal = (host == "127.0.0.1" || host == "localhost")
            && (baseURL?.port == nil || url.port == nil || url.port == baseURL?.port)
        if navigationAction.targetFrame?.isMainFrame == true && !isLocal {
            let scheme = (url.scheme ?? "").lowercased()
            if scheme == "http" || scheme == "https" || scheme == "mailto" {
                NSWorkspace.shared.open(url)
            }
            decisionHandler(.cancel)
            return
        }
        decisionHandler(.allow)
    }
}

// MARK: - Downloads (blob: exports and Content-Disposition attachments)

@available(macOS 11.3, *)
private final class DownloadHandler: NSObject, WKDownloadDelegate {
    private weak var parentWindow: NSWindow?
    private let onDone: (DownloadHandler) -> Void

    init(parentWindow: NSWindow?, onDone: @escaping (DownloadHandler) -> Void) {
        self.parentWindow = parentWindow
        self.onDone = onDone
    }

    func download(_ download: WKDownload,
                  decideDestinationUsing response: URLResponse,
                  suggestedFilename: String,
                  completionHandler: @escaping (URL?) -> Void) {
        let cleanName = suggestedFilename.isEmpty ? "proliferate-export.txt" : suggestedFilename
        let downloadsDir = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask).first
        let panel = NSSavePanel()
        panel.nameFieldStringValue = cleanName
        panel.directoryURL = downloadsDir
        panel.canCreateDirectories = true
        if let win = parentWindow {
            panel.beginSheetModal(for: win) { resp in
                completionHandler(resp == .OK ? panel.url : nil)
            }
        } else {
            completionHandler(panel.runModal() == .OK ? panel.url : nil)
        }
    }

    func downloadDidFinish(_ download: WKDownload) {
        onDone(self)
    }

    func download(_ download: WKDownload, didFailWithError error: Error, resumeData: Data?) {
        onDone(self)
    }
}

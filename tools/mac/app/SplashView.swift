// Proliferate macOS native host: dark startup splash view shown while Forge loads cards.
// Original Proliferate by Smiles; Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import AppKit

final class SplashView: NSView {
    private let titleLabel = NSTextField(labelWithString: "Proliferate")
    private let statusLabel = NSTextField(wrappingLabelWithString: "Starting Proliferate…")
    private let spinner = NSProgressIndicator()
    private let openLogsButton = NSButton(title: "Open Log Folder", target: nil, action: nil)
    private var logsURL: URL?

    static let backgroundColor = NSColor(srgbRed: 6.0 / 255.0, green: 8.0 / 255.0, blue: 15.0 / 255.0, alpha: 1.0)
    static let goldColor = NSColor(srgbRed: 232.0 / 255.0, green: 196.0 / 255.0, blue: 106.0 / 255.0, alpha: 1.0)
    static let inkColor = NSColor(srgbRed: 221.0 / 255.0, green: 227.0 / 255.0, blue: 240.0 / 255.0, alpha: 1.0)

    override init(frame frameRect: NSRect) {
        super.init(frame: frameRect)
        wantsLayer = true
        layer?.backgroundColor = Self.backgroundColor.cgColor

        titleLabel.font = NSFont.systemFont(ofSize: 32, weight: .semibold)
        titleLabel.textColor = Self.goldColor
        titleLabel.alignment = .center

        statusLabel.font = NSFont.systemFont(ofSize: 14, weight: .regular)
        statusLabel.textColor = Self.inkColor
        statusLabel.alignment = .center
        statusLabel.maximumNumberOfLines = 12
        statusLabel.preferredMaxLayoutWidth = 540

        spinner.style = .spinning
        spinner.controlSize = .regular
        spinner.startAnimation(nil)

        openLogsButton.bezelStyle = .rounded
        openLogsButton.target = self
        openLogsButton.action = #selector(openLogs)
        openLogsButton.isHidden = true

        let stack = NSStackView(views: [titleLabel, spinner, statusLabel, openLogsButton])
        stack.orientation = .vertical
        stack.alignment = .centerX
        stack.spacing = 16
        stack.translatesAutoresizingMaskIntoConstraints = false
        addSubview(stack)

        NSLayoutConstraint.activate([
            stack.centerXAnchor.constraint(equalTo: centerXAnchor),
            stack.centerYAnchor.constraint(equalTo: centerYAnchor),
            stack.widthAnchor.constraint(lessThanOrEqualToConstant: 560)
        ])
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func setStatus(_ text: String) {
        statusLabel.stringValue = text
        statusLabel.textColor = Self.inkColor
        spinner.isHidden = false
        spinner.startAnimation(nil)
        openLogsButton.isHidden = true
    }

    func showError(_ text: String, logsDir: URL?) {
        logsURL = logsDir
        statusLabel.stringValue = text
        statusLabel.textColor = NSColor(srgbRed: 1.0, green: 0.52, blue: 0.52, alpha: 1.0)
        spinner.stopAnimation(nil)
        spinner.isHidden = true
        openLogsButton.isHidden = (logsDir == nil)
    }

    @objc private func openLogs() {
        if let url = logsURL {
            NSWorkspace.shared.open(url)
        }
    }
}

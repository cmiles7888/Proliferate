// Proliferate macOS native host: pure launch/protocol parsing helpers (shared with unit tests).
// Original Proliferate by Smiles; Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import Foundation

struct LaunchOptions: Equatable {
    var externalURL: URL?
    var joinAddress: String?
    var devTools: Bool = false

    static func parse(_ args: [String], env: [String: String] = ProcessInfo.processInfo.environment) -> LaunchOptions {
        var opts = LaunchOptions()
        if env["PROLIFERATE_DEVTOOLS"] == "1" {
            opts.devTools = true
        }
        var i = 1
        while i < args.count {
            let arg = args[i]
            if arg == "--url", i + 1 < args.count {
                opts.externalURL = URL(string: args[i + 1])
                opts.devTools = true
                i += 2
            } else if arg == "--devtools" {
                opts.devTools = true
                i += 1
            } else if arg.lowercased().hasPrefix("proliferate://") {
                opts.joinAddress = arg
                i += 1
            } else {
                i += 1
            }
        }
        return opts
    }
}

enum JoinLinkParser {
    private static let joinRegex = try! NSRegularExpression(
        pattern: "^proliferate://(?:join/([A-HJ-NP-Z2-9]{6})|table/([A-HJ-NP-Z2-9]{16}))/?$",
        options: [.caseInsensitive]
    )

    /// Returns "#/online?join=..." or "#/online?table=..." for a valid proliferate:// link, else nil.
    static func fragment(for address: String) -> String? {
        guard address.count <= 64 else { return nil }
        let range = NSRange(address.startIndex..<address.endIndex, in: address)
        guard let match = joinRegex.firstMatch(in: address, options: [], range: range) else {
            return nil
        }
        if let r = Range(match.range(at: 1), in: address) {
            return "#/online?join=\(address[r].uppercased())"
        }
        if let r = Range(match.range(at: 2), in: address) {
            return "#/online?table=\(address[r].uppercased())"
        }
        return nil
    }
}

enum BackendEvent: Equatable {
    case ready(URL)
    case error(String)
}

enum BackendLineParser {
    static func parse(_ line: String) -> BackendEvent? {
        let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("PROLIFERATE_READY ") {
            let raw = String(trimmed.dropFirst("PROLIFERATE_READY ".count)).trimmingCharacters(in: .whitespaces)
            if let url = URL(string: raw),
               let scheme = url.scheme?.lowercased(), (scheme == "http" || scheme == "https"),
               let host = url.host?.lowercased(), (host == "127.0.0.1" || host == "localhost") {
                return .ready(url)
            }
            return nil
        }
        if trimmed.hasPrefix("PROLIFERATE_ERROR ") {
            let raw = String(trimmed.dropFirst("PROLIFERATE_ERROR ".count))
                .replacingOccurrences(of: "\\n", with: "\n")
            return .error(raw)
        }
        return nil
    }
}

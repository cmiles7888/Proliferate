// Unit tests for Proliferate's native macOS Swift host parsing logic (LaunchConfig.swift).
// Original Proliferate by Smiles; Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import Foundation

@main
enum HostTests {
    static var passed = 0
    static var failed = 0

    static func check(_ cond: Bool, _ name: String) {
        if cond {
            passed += 1
            print("PASS \(name)")
        } else {
            failed += 1
            print("FAIL \(name)")
        }
    }

    static func main() {
        // 1. JoinLinkParser (mirrors bridge/test/mtgar/bridge/JoinLinkTests.java)
        check(JoinLinkParser.fragment(for: "proliferate://join/K7QP4M") == "#/online?join=K7QP4M",
              "join link: valid 6-char room code")
        check(JoinLinkParser.fragment(for: "PROLIFERATE://JOIN/k7qp4m/") == "#/online?join=K7QP4M",
              "join link: case-insensitive + trailing slash")
        check(JoinLinkParser.fragment(for: "proliferate://table/ABCDEFGHJKLMNPQR") == "#/online?table=ABCDEFGHJKLMNPQR",
              "table link: valid 16-char code")
        check(JoinLinkParser.fragment(for: "proliferate://join/K7QP4") == nil,
              "join link: rejects too-short code")
        check(JoinLinkParser.fragment(for: "proliferate://join/K7QP4M9") == nil,
              "join link: rejects too-long code")
        check(JoinLinkParser.fragment(for: "proliferate://join/I0O1AB") == nil,
              "join link: rejects ambiguous characters (I, O, 0, 1)")
        check(JoinLinkParser.fragment(for: "proliferate://join/K7QP4M?extra=1") == nil,
              "join link: rejects query injection")
        check(JoinLinkParser.fragment(for: "proliferate://join/../../etc") == nil,
              "join link: rejects path traversal")
        check(JoinLinkParser.fragment(for: "javascript:alert(1)") == nil,
              "join link: rejects javascript: scheme")
        check(JoinLinkParser.fragment(for: "https://example.com/join/K7QP4M") == nil,
              "join link: rejects https: scheme")
        check(JoinLinkParser.fragment(for: "proliferate://join/" + String(repeating: "A", count: 80)) == nil,
              "join link: rejects oversized URL")

        // 2. LaunchOptions.parse
        let plain = LaunchOptions.parse(["Proliferate"], env: [:])
        check(plain.externalURL == nil && plain.joinAddress == nil && !plain.devTools,
              "launch options: defaults")

        let withURL = LaunchOptions.parse(["Proliferate", "--url", "http://127.0.0.1:7778/app/"], env: [:])
        check(withURL.externalURL?.absoluteString == "http://127.0.0.1:7778/app/" && withURL.devTools,
              "launch options: --url enables devTools and sets externalURL")

        let withEnv = LaunchOptions.parse(["Proliferate"], env: ["PROLIFERATE_DEVTOOLS": "1"])
        check(withEnv.devTools && withEnv.externalURL == nil,
              "launch options: PROLIFERATE_DEVTOOLS=1 enables devTools")

        let withJoin = LaunchOptions.parse(["Proliferate", "proliferate://join/K7QP4M"], env: [:])
        check(withJoin.joinAddress == "proliferate://join/K7QP4M",
              "launch options: captures proliferate:// argument")

        // 3. BackendLineParser.parse
        check(BackendLineParser.parse("PROLIFERATE_READY http://127.0.0.1:7778/app/")
              == .ready(URL(string: "http://127.0.0.1:7778/app/")!),
              "backend line: parses PROLIFERATE_READY on 127.0.0.1")
        check(BackendLineParser.parse("PROLIFERATE_READY http://127.0.0.1:54368/app/#/online?join=K7QP4M")
              == .ready(URL(string: "http://127.0.0.1:54368/app/#/online?join=K7QP4M")!),
              "backend line: parses PROLIFERATE_READY with dynamic port and hash fragment")
        check(BackendLineParser.parse("PROLIFERATE_READY https://evil.example/app/") == nil,
              "backend line: refuses non-loopback PROLIFERATE_READY URL")
        check(BackendLineParser.parse("PROLIFERATE_READY file:///etc/passwd") == nil,
              "backend line: refuses file:// PROLIFERATE_READY URL")
        check(BackendLineParser.parse("PROLIFERATE_ERROR Line 1\\nLine 2")
              == .error("Line 1\nLine 2"),
              "backend line: parses PROLIFERATE_ERROR and restores newlines")
        check(BackendLineParser.parse("Original Proliferate by Smiles") == nil,
              "backend line: ignores normal log output")

        print("\nSwift host unit tests: \(passed) passed, \(failed) failed")
        exit(failed == 0 ? 0 : 1)
    }
}

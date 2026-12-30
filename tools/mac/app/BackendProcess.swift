// Proliferate macOS native host: Java backend process lifecycle.
// Original Proliferate by Smiles; Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
import Foundation

final class BackendProcess {
    var onReady: ((URL) -> Void)?
    var onError: ((String, URL?) -> Void)?
    var onTerminated: ((Int32) -> Void)?

    private var process: Process?
    private var outputPipe: Pipe?
    private var logHandle: FileHandle?
    private var lineBuffer = Data()
    private let queue = DispatchQueue(label: "com.proliferatemtg.backend")
    private(set) var readyURL: URL?
    private(set) var logFileURL: URL?
    private(set) var logsDirURL: URL?
    private var stopping = false
    private var reportedError = false

    func start(joinAddress: String?) {
        queue.async { [weak self] in
            self?.startLocked(joinAddress: joinAddress)
        }
    }

    private func startLocked(joinAddress: String?) {
        let dataDir = resolveDataDir()
        let logsDir = dataDir.appendingPathComponent("logs", isDirectory: true)
        self.logsDirURL = logsDir
        try? FileManager.default.createDirectory(at: logsDir, withIntermediateDirectories: true)

        let logFile = logsDir.appendingPathComponent("launcher.log")
        self.logFileURL = logFile
        rotateLogIfNeeded(logFile, logsDir: logsDir)
        if !FileManager.default.fileExists(atPath: logFile.path) {
            FileManager.default.createFile(atPath: logFile.path, contents: nil)
        }
        self.logHandle = try? FileHandle(forWritingTo: logFile)
        self.logHandle?.seekToEndOfFile()

        let contentsURL = Bundle.main.bundleURL.appendingPathComponent("Contents", isDirectory: true)
        guard let javaURL = pickJavaRuntime(contentsURL: contentsURL) else {
            let msg = "Could not find the bundled Java runtime inside \(Bundle.main.bundleURL.lastPathComponent)."
            writeLog("ERROR: \(msg)\n")
            DispatchQueue.main.async { [weak self] in
                self?.onError?(msg, logsDir)
            }
            return
        }

        let arch = currentArch()
        let translated = sysctlInt("sysctl.proc_translated")
        let runtimeName = javaURL.deletingLastPathComponent().deletingLastPathComponent().lastPathComponent
        writeLog("\(timestamp()) launcher: \(arch), translated \(translated), Java \(runtimeName) (native WKWebView host)\n")

        let appDir = contentsURL.appendingPathComponent("app", isDirectory: true)
        let cp = "\(appDir.appendingPathComponent("bridge.jar").path):\(appDir.appendingPathComponent("forge.jar").path)"
        var arguments = [
            "-Xmx256m",
            "-Dapple.awt.UIElement=true",
            "-Dfile.encoding=UTF-8",
            "-cp", cp,
            "mtgar.bridge.ProliferateMain"
        ]
        if let join = joinAddress, !join.isEmpty {
            arguments.append(join)
        }

        let proc = Process()
        proc.executableURL = javaURL
        proc.arguments = arguments

        var env = ProcessInfo.processInfo.environment
        env["PROLIFERATE_NATIVE_WINDOW"] = "1"
        proc.environment = env

        let pipe = Pipe()
        proc.standardOutput = pipe
        proc.standardError = pipe
        self.outputPipe = pipe
        self.process = proc

        pipe.fileHandleForReading.readabilityHandler = { [weak self] handle in
            let chunk = handle.availableData
            if chunk.isEmpty {
                handle.readabilityHandler = nil
                return
            }
            self?.queue.async {
                self?.handleOutput(chunk)
            }
        }

        proc.terminationHandler = { [weak self] terminated in
            self?.queue.async {
                self?.outputPipe?.fileHandleForReading.readabilityHandler = nil
                let remaining = self?.outputPipe?.fileHandleForReading.readDataToEndOfFile() ?? Data()
                if !remaining.isEmpty {
                    self?.handleOutput(remaining)
                }
                self?.flushRemainder()
                let code = terminated.terminationStatus
                let wasStopping = self?.stopping ?? false
                let hadError = self?.reportedError ?? false
                let wasReady = self?.readyURL != nil
                self?.writeLog("\(self?.timestamp() ?? "") backend exited with status \(code)\n")
                try? self?.logHandle?.close()
                self?.logHandle = nil
                DispatchQueue.main.async {
                    if !wasStopping && code != 0 && !hadError {
                        let fallbackMsg = wasReady
                            ? "Proliferate's server stopped unexpectedly (exit code \(code))."
                            : "Proliferate could not start (exit code \(code))."
                        self?.onError?(fallbackMsg, logsDir)
                    } else {
                        self?.onTerminated?(code)
                    }
                }
            }
        }

        do {
            try proc.run()
        } catch {
            let msg = "Failed to start Java runtime: \(error.localizedDescription)"
            writeLog("ERROR: \(msg)\n")
            DispatchQueue.main.async { [weak self] in
                self?.onError?(msg, logsDir)
            }
        }
    }

    func stopGracefully(completion: @escaping () -> Void) {
        queue.async { [weak self] in
            guard let self else {
                DispatchQueue.main.async { completion() }
                return
            }
            self.stopping = true
            guard let proc = self.process, proc.isRunning else {
                DispatchQueue.main.async { completion() }
                return
            }

            if let url = self.readyURL,
               var comps = URLComponents(url: url, resolvingAgainstBaseURL: false) {
                comps.path = "/api/app/quit"
                comps.fragment = nil
                comps.query = nil
                if let quitURL = comps.url {
                    var req = URLRequest(url: quitURL)
                    req.httpMethod = "POST"
                    req.timeoutInterval = 2.5
                    let sem = DispatchSemaphore(value: 0)
                    URLSession.shared.dataTask(with: req) { _, _, _ in sem.signal() }.resume()
                    _ = sem.wait(timeout: .now() + 2.5)
                }
            }

            let deadline = Date().addingTimeInterval(5.0)
            while proc.isRunning && Date() < deadline {
                Thread.sleep(forTimeInterval: 0.1)
            }
            if proc.isRunning {
                proc.terminate()
                let killDeadline = Date().addingTimeInterval(2.0)
                while proc.isRunning && Date() < killDeadline {
                    Thread.sleep(forTimeInterval: 0.1)
                }
            }
            if proc.isRunning {
                kill(proc.processIdentifier, SIGKILL)
            }
            DispatchQueue.main.async { completion() }
        }
    }

    private func handleOutput(_ data: Data) {
        logHandle?.write(data)
        lineBuffer.append(data)
        let newline = Data([0x0A])
        while let range = lineBuffer.range(of: newline) {
            let lineData = lineBuffer.subdata(in: 0..<range.lowerBound)
            lineBuffer.removeSubrange(0..<range.upperBound)
            if let line = String(data: lineData, encoding: .utf8) {
                processLine(line.trimmingCharacters(in: .whitespacesAndNewlines))
            }
        }
    }

    private func flushRemainder() {
        guard !lineBuffer.isEmpty else { return }
        if let line = String(data: lineBuffer, encoding: .utf8) {
            processLine(line.trimmingCharacters(in: .whitespacesAndNewlines))
        }
        lineBuffer.removeAll()
    }

    private func processLine(_ line: String) {
        guard let event = BackendLineParser.parse(line) else { return }
        switch event {
        case .ready(let url):
            readyURL = url
            DispatchQueue.main.async { [weak self] in
                self?.onReady?(url)
            }
        case .error(let msg):
            reportedError = true
            let dir = logsDirURL
            DispatchQueue.main.async { [weak self] in
                self?.onError?(msg, dir)
            }
        }
    }

    private func writeLog(_ text: String) {
        if let data = text.data(using: .utf8) {
            logHandle?.write(data)
        }
    }

    private func resolveDataDir() -> URL {
        if let override = ProcessInfo.processInfo.environment["PROLIFERATE_DATA_DIR"], !override.isEmpty {
            return URL(fileURLWithPath: override, isDirectory: true)
        }
        let appSupport = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent("Library/Application Support", isDirectory: true)
        return appSupport.appendingPathComponent("Proliferate", isDirectory: true)
    }

    private func rotateLogIfNeeded(_ logFile: URL, logsDir: URL) {
        guard let attrs = try? FileManager.default.attributesOfItem(atPath: logFile.path),
              let size = attrs[.size] as? NSNumber,
              size.intValue > 1_000_000 else {
            return
        }
        let prev = logsDir.appendingPathComponent("launcher.previous.log")
        try? FileManager.default.removeItem(at: prev)
        try? FileManager.default.moveItem(at: logFile, to: prev)
    }

    private func pickJavaRuntime(contentsURL: URL) -> URL? {
        let arm = contentsURL.appendingPathComponent("runtime-arm64/bin/java")
        let x64 = contentsURL.appendingPathComponent("runtime-x64/bin/java")
        let isArmCapable = sysctlInt("hw.optional.arm64") == 1
        let fm = FileManager.default
        if isArmCapable && fm.isExecutableFile(atPath: arm.path) {
            return arm
        }
        if fm.isExecutableFile(atPath: x64.path) {
            return x64
        }
        if fm.isExecutableFile(atPath: arm.path) {
            return arm
        }
        return nil
    }

    private func sysctlInt(_ name: String) -> Int32 {
        var value: Int32 = 0
        var size = MemoryLayout<Int32>.size
        if sysctlbyname(name, &value, &size, nil, 0) == 0 {
            return value
        }
        return 0
    }

    private func currentArch() -> String {
        var sysinfo = utsname()
        uname(&sysinfo)
        return withUnsafePointer(to: &sysinfo.machine) {
            $0.withMemoryRebound(to: CChar.self, capacity: Int(_SYS_NAMELEN)) {
                String(cString: $0)
            }
        }
    }

    private func timestamp() -> String {
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return fmt.string(from: Date())
    }
}

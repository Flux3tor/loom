import SwiftUI
import AppKit
import Combine
import loom

@main
struct loom: App {
    var body: some Scene {
        MenuBarExtra("loom", systemImage: "link") {
            loomMenuView()
        }
        .menuBarExtraStyle(.window)
    }
}

@MainActor
final class loomViewModel: ObservableObject {
    @Published var showPairing = false
    let connectionManager = ConnectionManager()
    let clipboardSync: ClipboardSyncManager

    init() {
        self.clipboardSync = ClipboardSyncManager(sender: connectionManager)
    }
}

struct loomMenuView: View {
    @StateObject private var model: loomViewModel
    @StateObject private var discovery: DiscoveryService

    init() {
        let vm = loomViewModel()
        _model = StateObject(wrappedValue: vm)
        _discovery = StateObject(wrappedValue: DiscoveryService(connectionManager: vm.connectionManager))
    }

    private let background = Color(
        red: 0.063,
        green: 0.063,
        blue: 0.063
    )

    private let surface = Color(
        red: 0.11,
        green: 0.11,
        blue: 0.11
    )

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            header
            connectionCard
            features

            Divider()

            menuActions

            Divider()

            footer
        }
        .padding(20)
        .frame(width: 340)
        .background(background)
        .preferredColorScheme(.dark)
        .onAppear {
            discovery.start()
            model.clipboardSync.start()

            // Route incoming clipboard messages from peers to the local sync manager.
            model.connectionManager.onClipboardReceived = { [weak model] text in
                model?.clipboardSync.onIncomingClipboard(text: text)
            }
        }
        .popover(isPresented: $model.showPairing) {
            pairingView
        }
    }

    private var header: some View {
        HStack {
            VStack(alignment: .leading, spacing: 3) {
                Text("loom.")
                    .font(.system(size: 36, weight: .bold))
                    .tracking(-2)
                
                Text("your devices, in sync.")
                    .font(.system(size: 12))
                    .foregroundStyle(.secondary)
            }

            Spacer()

            Image(systemName: "link")
                .font(.system(size: 24))
                .foregroundStyle(.secondary)
        }
    }

    private var connectionCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: "iphone")
                    .font(.system(size: 26))
                    .frame(width: 42, height: 42)
                    .background(
                        Color.white.opacity(0.06),
                        in: RoundedRectangle(cornerRadius: 10)
                    )

                VStack(alignment: .leading, spacing: 4) {
                    Text("No device connected")
                        .font(.system(size: 14, weight: .semibold))
                    
                    Text("Pair your Android device")
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                }

                Spacer()
            }

            Button {
                model.showPairing.toggle()
            } label: {
                HStack {
                    Image(systemName: "plus")
                    Text("Pair a device")
                }
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(.black)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 11)
                .background(
                    Color.white,
                    in: RoundedRectangle(cornerRadius: 9)
                )
            }
            .buttonStyle(.plain)
        }
        .padding(14)
        .background(
            surface,
            in: RoundedRectangle(cornerRadius: 14)
        )
    }

    private var features: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("FEATURES")
                .font(.system(size: 10, weight: .semibold))
                .tracking(2)
                .foregroundStyle(.secondary)

            FeatureRow(
                title: "Clip",
                subtitle: "Clipboard synchronization",
                icon: "clipboard"
            )

            FeatureRow(
                title: "Notify",
                subtitle: "Notification mirroring",
                icon: "bell"
            )
        }
    }

    private var menuActions: some View {
        VStack(spacing: 4) {
            actionRow(
                title: "Clipboard history",
                icon: "clock.arrow.circlepath"
            )
            
            actionRow(
                title: "Manage devices",
                icon: "desktopcomputer.and.iphone"
            )

            actionRow(
                title: "Settings",
                icon: "gearshape"
            )
        }
    }

    private func actionRow(
        title: String,
        icon: String
    ) -> some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .frame(width: 20)

            Text(title)
                .font(.system(size: 13))

            Spacer()

            Image(systemName: "chevron.right")
                .font(.system(size: 9))            
        }
        .foregroundStyle(.secondary)
        .padding(.vertical, 8)
        .padding(.horizontal, 4)
    }

    private var footer: some View {
        HStack {
            Circle()
                .fill(Color.gray)
                .frame(width: 6, height: 6)
            
            Text(discovery.status)
                .font(.system(size: 11))
                .foregroundStyle(.secondary)

            Spacer()

            Button {
                NSApplication.shared.terminate(nil)
            } label: {
                Image(systemName: "power")
                    .font(.system(size: 13))
                    .foregroundStyle(.secondary)
            }
            .buttonStyle(.plain)
            .help("Quit loom")
        }
    }

    private var pairingView: some View {
        PairingView(
            onDismiss: { model.showPairing = false },
            connectionManager: model.connectionManager,
            clipboardSync: model.clipboardSync
        )
    }
}

/// Full pairing UI for macOS. Shows the local fingerprint, collects the peer's
/// fingerprint and address, initiates a narrow mutual-TLS pairing handshake, and
/// presents an out-of-band confirmation step before pinning the peer's trust.
private struct PairingView: View {
    let onDismiss: () -> Void
    let connectionManager: ConnectionManager
    let clipboardSync: ClipboardSyncManager

    @State private var peerAddress = ""
    @State private var peerFingerprint = ""
    @State private var isPairing = false
    @State private var pairingMessage = ""
    @State private var pairingError = false
    @State private var showingConfirm = false
    @State private var confirmDeviceName = ""
    @State private var confirmPeerFingerprint = ""
    @State private var confirmPeerAddress = ""
    @State private var pairingSessionId: UUID?

    var body: some View {
        VStack(spacing: 14) {
            Image(systemName: "antenna.radiowaves.left.and.right")
                .font(.system(size: 30))

            Text("Pair a device")
                .font(.headline)

            // MARK: Local fingerprint
            VStack(alignment: .leading, spacing: 6) {
                Text("Your fingerprint")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                Text(DeviceIdentity.shared.localFingerprint)
                    .font(.system(size: 10, design: .monospaced))
                    .foregroundStyle(.primary)
                    .padding(8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 6))
            }

            // MARK: Peer fingerprint input
            VStack(alignment: .leading, spacing: 6) {
                Text("Peer's fingerprint (from their device)")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                TextField("SHA-256 fingerprint", text: $peerFingerprint)
                    .textFieldStyle(.roundedBorder)
                    .font(.system(size: 11, design: .monospaced))
            }

            // MARK: Peer address input
            VStack(alignment: .leading, spacing: 6) {
                Text("Peer address (host:port)")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                TextField("e.g. 192.168.1.42:8080", text: $peerAddress)
                    .textFieldStyle(.roundedBorder)
            }

            // MARK: Status message
            if !pairingMessage.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: pairingError ? "xmark.circle.fill" : "checkmark.circle.fill")
                        .foregroundStyle(pairingError ? .red : .green)
                        .font(.caption)
                    Text(pairingMessage)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            // MARK: Pair button
            Button {
                Task {
                    await pair()
                }
            } label: {
                if isPairing {
                    ProgressView()
                } else {
                    Text("Pair")
                }
            }
            .disabled(isPairing || peerAddress.isEmpty || peerFingerprint.isEmpty)
            .buttonStyle(.plain)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 8)
            .background(
                Color.white.opacity(isPairing || peerAddress.isEmpty || peerFingerprint.isEmpty ? 0.06 : 0.18),
                in: RoundedRectangle(cornerRadius: 8)
            )
            .foregroundStyle(isPairing || peerAddress.isEmpty || peerFingerprint.isEmpty ? .secondary : .primary)

            Divider()

            // MARK: Confirmation step
            if showingConfirm {
                VStack(alignment: .leading, spacing: 10) {
                    Text("Confirm pairing")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    Text("The fingerprint below matched the peer's certificate during the TLS handshake. Confirm to trust this device?")
                        .font(.caption)
                        .foregroundStyle(.secondary)

                    VStack(alignment: .leading, spacing: 6) {
                        Text("Device: \(confirmDeviceName)")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Text(confirmPeerFingerprint)
                            .font(.system(size: 10, design: .monospaced))
                            .foregroundStyle(.primary)
                            .padding(6)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 6))
                    }

                    HStack(spacing: 10) {
                        Button("Cancel") {
                            showingConfirm = false
                            pairingMessage = ""
                            pairingError = false
                        }
                        .buttonStyle(.plain)
                        .foregroundStyle(.secondary)

                        Button("Confirm") {
                            Task {
                                await confirmPairing()
                            }
                        }
                        .buttonStyle(.plain)
                        .foregroundStyle(.green)
                    }
                }
                .padding(10)
                .background(Color.white.opacity(0.04), in: RoundedRectangle(cornerRadius: 8))
            }

            Divider()

            // MARK: Paired devices
            VStack(alignment: .leading, spacing: 6) {
                Text("Paired devices")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                if PairingManager.shared.pairedDevices.isEmpty {
                    Text("No paired devices")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(PairingManager.shared.pairedDevices, id: \.fingerprint) { device in
                        HStack(spacing: 8) {
                            Text(DeviceIdentity.formatFingerprint(device.fingerprint))
                                .font(.system(size: 10, design: .monospaced))
                                .foregroundStyle(.secondary)
                            Spacer()
                            Text(device.name)
                                .font(.caption)
                                .foregroundStyle(.primary)
                            Button("Revoke") {
                                try? PairingManager.shared.forget(device.fingerprint)
                            }
                            .buttonStyle(.plain)
                            .font(.caption2)
                            .foregroundStyle(.red)
                        }
                        .padding(6)
                        .background(Color.white.opacity(0.03), in: RoundedRectangle(cornerRadius: 6))
                    }
                }
            }

            Button("Close") {
                onDismiss()
            }
            .buttonStyle(.plain)
            .foregroundStyle(.secondary)
        }
        .padding(20)
        .frame(width: 320)
    }

    // MARK: - Actions

    private func pair() async {
        isPairing = true
        pairingMessage = ""
        pairingError = false

        let parts = peerAddress.split(separator: ":")
        guard parts.count == 2, let port = UInt16(parts[1]) else {
            pairingMessage = "Invalid address format. Use host:port"
            pairingError = true
            isPairing = false
            return
        }

        let host = String(parts[0])
        let normalizedFp: String
        do {
            normalizedFp = try DeviceIdentity.normalizeFingerprint(peerFingerprint)
        } catch {
            pairingMessage = "Invalid fingerprint (expect 64 hex chars)"
            pairingError = true
            isPairing = false
            return
        }

        // Create a pairing session so the OOB confirmation step can pin trust.
        let session = PairingManager.shared.beginPairing(
            peerName: "Peer (\(host))",
            peerAddress: peerAddress
        )

        let success = await connectionManager.pair(
            host: host,
            port: port,
            expectedPeerFingerprint: normalizedFp
        )

        await MainActor.run {
            if success {
                // TLS handshake already verified the fingerprint; record it as observed.
                try? PairingManager.shared.observePeerFingerprint(
                    sessionId: session.id,
                    fingerprint: normalizedFp
                )
                pairingSessionId = session.id
                confirmDeviceName = "Peer (\(host))"
                confirmPeerFingerprint = normalizedFp
                confirmPeerAddress = peerAddress
                showingConfirm = true
            } else {
                pairingMessage = "Pairing failed — check address and fingerprint"
                pairingError = true
            }
            isPairing = false
        }
    }

    private func confirmPairing() async {
        guard let sessionId = pairingSessionId else {
            pairingMessage = "Pairing session lost"
            pairingError = true
            showingConfirm = false
            return
        }

        do {
            try PairingManager.shared.confirm(
                sessionId: sessionId,
                peerFingerprint: confirmPeerFingerprint
            )
        } catch {
            pairingMessage = "Confirm failed: \(error.localizedDescription)"
            pairingError = true
            showingConfirm = false
            return
        }

        showingConfirm = false
        pairingSessionId = nil

        // Connect clipboard sync to the paired device so clipboard messages
        // can be sent to and received from this peer.
        let parts = confirmPeerAddress.split(separator: ":")
        if parts.count == 2, let port = UInt16(parts[1]) {
            let device = Device(
                name: confirmDeviceName,
                addresses: [String(parts[0])],
                port: port
            )
            clipboardSync.setConnectedDevice(device)
        }

        pairingMessage = "Paired with \(confirmDeviceName)"
        pairingError = false
        peerAddress = ""
        peerFingerprint = ""
        confirmPeerAddress = ""
    }
}

struct FeatureRow: View {
    let title: String
    let subtitle: String
    let icon: String

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 17))
                .frame(width: 38, height: 38)
                .background(
                    Color.white.opacity(0.06),
                    in: RoundedRectangle(cornerRadius: 9)
                )

                VStack(alignment: .leading, spacing: 3) {
                    Text(title)
                        .font(.system(size: 14, weight: .semibold))

                    Text(subtitle)
                        .font(.system(size: 11))
                        .foregroundStyle(.secondary)
                }

                Spacer()

                Toggle("", isOn: .constant(false))
                    .toggleStyle(.switch)
                    .labelsHidden()
                    .controlSize(.small)
                    .disabled(true)
        }
        .padding(12)
        .background(
            Color.white.opacity(0.045),
            in: RoundedRectangle(cornerRadius: 12)
        )
    }
}
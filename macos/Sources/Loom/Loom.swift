import SwiftUI
import AppKit
import Combine
import UserNotifications
import loom

@main
@MainActor
struct loom: App {
    @StateObject private var model = LoomViewModel()

    var body: some Scene {
        MenuBarExtra("loom", systemImage: "link") {
            LoomMenuView(model: model)
        }
        .menuBarExtraStyle(.window)
    }
}

@MainActor
final class LoomViewModel: ObservableObject {
    @Published var showPairing = false
    @Published var showClipboardHistory = false
    @Published var historyEnabled = ClipboardHistoryManager.shared.isEnabled
    @Published var historyItems = ClipboardHistoryManager.shared.items

    func refreshClipboardHistory() {
        historyEnabled = ClipboardHistoryManager.shared.isEnabled
        historyItems = ClipboardHistoryManager.shared.items
    }
    @Published var showSettings = false
    @Published var pairedDeviceName: String?
    @Published var connectedDeviceName: String?
    @Published var connectionStatus = "Disconnected"
    @Published var pairedDevices: [PairedDevice] = []
    @Published var clipboardEnabled = true {
        didSet {
            defaults.set(clipboardEnabled, forKey: "clipboardEnabled")
            clipboardSync.setEnabled(clipboardEnabled)
        }
    }
    @Published private(set) var notificationEnabled = false
    @Published private(set) var notificationPermissionMessage = ""
    @Published private(set) var connectedFingerprint: String?
    private var approvalID: UUID?

    let connectionManager = ConnectionManager()
    let clipboardSync: ClipboardSyncManager
    let discovery: DiscoveryService
    private let defaults = UserDefaults.standard

    init() {
        self.clipboardSync = ClipboardSyncManager(sender: connectionManager, recordHistory: { ClipboardHistoryManager.shared.add($0) })
        self.discovery = DiscoveryService(connectionManager: connectionManager)
        defaults.register(defaults: ["clipboardEnabled": true, "notificationEnabled": false])
        clipboardEnabled = defaults.bool(forKey: "clipboardEnabled")
        clipboardSync.setEnabled(clipboardEnabled)
        connectionManager.onConnectionEstablished = { [weak self] device in
            Task { @MainActor in
                guard let self else { return }
                self.connectedFingerprint = device.peerFingerprint
                self.connectedDeviceName = device.name
                self.clipboardSync.setConnectedDevice(device)
                self.refreshPairedDevices()
                self.connectionStatus = "Connected to \(device.name)"
            }
        }

        connectionManager.onConnectionLost = { [weak self] fingerprint in
            Task { @MainActor in
                guard let self, self.connectedFingerprint == fingerprint else { return }
                self.connectedFingerprint = nil
                self.connectedDeviceName = nil
                self.clipboardSync.setConnectedDevice(nil)
                self.connectionStatus = "Disconnected"
            }
        }

        connectionManager.onPairingHello = { [weak self] name, _ in
            guard let self else { return false }
            return await self.askForApproval(name: name)
        }

        connectionManager.onClipboardReceived = { [weak self] text in
            Task { @MainActor in
                self?.clipboardSync.onIncomingClipboard(text: text)
            }
        }

        connectionManager.onNotificationReceived = { [weak self] message in
            Task { @MainActor in
                self?.receiveNotification(message)
            }
        }

        discovery.start()
        clipboardSync.start()
        refreshPairedDevices()
        if defaults.bool(forKey: "notificationEnabled") {
            setNotificationEnabled(true)
        }
    }

    private func askForApproval(name: String) -> Bool {
        guard approvalID == nil else { return false }
        let id = UUID()
        approvalID = id
        showPairing = false
        let alert = NSAlert()
        alert.messageText = "Pair with \(name)?"
        alert.informativeText = "This device will be able to sync clipboard text and notifications with your Mac. Only accept devices you recognize."
        alert.addButton(withTitle: "Decline")
        alert.addButton(withTitle: "Accept")
        alert.window.appearance = NSAppearance(named: .darkAqua)
        NSApp.activate(ignoringOtherApps: true)
        let timer = Timer(timeInterval: 85, repeats: false) { [weak self] _ in
            Task { @MainActor in
                if self?.approvalID == id { NSApp.abortModal() }
            }
        }
        RunLoop.main.add(timer, forMode: .modalPanel)
        let response = alert.runModal()
        timer.invalidate()
        approvalID = nil
        return response == .alertSecondButtonReturn
    }

    func setNotificationEnabled(_ enabled: Bool) {
        guard enabled else {
            notificationEnabled = false
            defaults.set(false, forKey: "notificationEnabled")
            return
        }
        guard Bundle.main.bundleIdentifier != nil else {
            notificationPermissionMessage = "Run the bundled loom.app to enable macOS notifications."
            return
        }
        Task { @MainActor in
            let allowed = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
            notificationEnabled = allowed
            defaults.set(allowed, forKey: "notificationEnabled")
            notificationPermissionMessage = allowed ? "" : "Allow loom in System Settings → Notifications."
        }
    }

    private func receiveNotification(_ message: LoomMessage) {
        guard notificationEnabled, Bundle.main.bundleIdentifier != nil else { return }
        let center = UNUserNotificationCenter.current()
        switch message {
        case let .notification(id, app, title, body, _):
            let content = UNMutableNotificationContent()
            content.title = app
            content.subtitle = title
            content.body = body
            center.add(UNNotificationRequest(identifier: id, content: content, trigger: nil)) { _ in }
        case let .notificationRemoved(id):
            center.removeDeliveredNotifications(withIdentifiers: [id])
            center.removePendingNotificationRequests(withIdentifiers: [id])
        default:
            break
        }
    }

    func renameDevice(_ fingerprint: String, name: String) {
        do {
            try PairingManager.shared.rename(fingerprint, name: name)
            refreshPairedDevices()
        } catch {}
    }

    func forgetDevice(_ fingerprint: String) {
        do {
            try PairingManager.shared.forget(fingerprint)
            connectionManager.disconnect(fingerprint: fingerprint)
            if connectedFingerprint == fingerprint {
                connectedFingerprint = nil
                connectedDeviceName = nil
                clipboardSync.setConnectedDevice(nil)
                connectionStatus = "Disconnected"
            }
            refreshPairedDevices()
        } catch {}
    }

    private func refreshPairedDevices() {
        pairedDevices = PairingManager.shared.pairedDevices
        pairedDeviceName = pairedDevices.first?.name
    }
}

private final class MenuPresentationState: ObservableObject {
    @Published var showDevices = false
    @Published var pairAfterDevices = false
}

private final class ActionRowPresentationState: ObservableObject {
    @Published var hovered = false
}

private final class DeviceRowPresentationState: ObservableObject {
    @Published var renameOpen = false
    @Published var name = ""
    @Published var forgetOpen = false
}

private final class ClipboardHistoryPresentationState: ObservableObject {
    @Published var confirmClear = false
}

private final class HistoryRowPresentationState: ObservableObject {
    @Published var copied = false
}

private enum LoomPalette {
    static let background = Color(red: 16.0/255.0, green: 16.0/255.0, blue: 16.0/255.0)
    static let surface = Color(red: 25.0/255.0, green: 25.0/255.0, blue: 25.0/255.0)
    static let elevated = Color(red: 40.0/255.0, green: 40.0/255.0, blue: 40.0/255.0)
    static let border = Color(red: 52.0/255.0, green: 52.0/255.0, blue: 52.0/255.0)
    static let foreground = Color(red: 245.0/255.0, green: 245.0/255.0, blue: 245.0/255.0)
    static let muted = Color(red: 163.0/255.0, green: 163.0/255.0, blue: 163.0/255.0)
}

private struct LoomCard: ViewModifier {
    var radius: CGFloat = 13

    func body(content: Content) -> some View {
        content
            .background(LoomPalette.surface, in: RoundedRectangle(cornerRadius: radius))
            .overlay(RoundedRectangle(cornerRadius: radius).strokeBorder(LoomPalette.border, lineWidth: 1))
    }
}

private struct LoomPrimaryButton: ButtonStyle {
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 12, weight: .semibold))
            .foregroundStyle(enabled ? LoomPalette.background : LoomPalette.muted)
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .frame(maxWidth: .infinity)
            .background(enabled ? LoomPalette.foreground.opacity(configuration.isPressed ? 0.8 : 1) : LoomPalette.elevated,
                        in: RoundedRectangle(cornerRadius: 9))
    }
}

private struct LoomQuietButton: ButtonStyle {
    @Environment(\.isEnabled) private var enabled

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .foregroundStyle(enabled ? LoomPalette.foreground : LoomPalette.muted)
            .padding(7)
            .background(configuration.isPressed ? LoomPalette.elevated : Color.clear,
                        in: RoundedRectangle(cornerRadius: 7))
            .contentShape(Rectangle())
    }
}

private struct Tile: View {
    let icon: String
    var size: CGFloat = 34

    var body: some View {
        Image(systemName: icon)
            .font(.system(size: size > 40 ? 22 : 15, weight: .medium))
            .foregroundStyle(LoomPalette.foreground)
            .frame(width: size, height: size)
            .background(LoomPalette.elevated, in: RoundedRectangle(cornerRadius: size > 40 ? 12 : 9))
            .accessibilityHidden(true)
    }
}

private struct StatusPill: View {
    let title: String
    let active: Bool
    var body: some View {
        HStack(spacing: 5) {
            Circle().fill(active ? LoomPalette.foreground : LoomPalette.muted)
                .frame(width: 5, height: 5)
                .accessibilityHidden(true)
            Text(title)
                .font(.system(size: 10, weight: .medium))
                .foregroundStyle(active ? LoomPalette.foreground : LoomPalette.muted)
                .lineLimit(1)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 5)
        .background(LoomPalette.elevated, in: Capsule())
    }
}

private struct SectionLabel: View {
    let title: String
    var body: some View {
        Text(title)
            .font(.system(size: 11, weight: .semibold))
            .foregroundStyle(LoomPalette.muted)
    }
}

private struct LoomSwitchStyle: ToggleStyle {
    let title: String

    func makeBody(configuration: Configuration) -> some View {
        Button {
            configuration.isOn.toggle()
        } label: {
            ZStack(alignment: configuration.isOn ? .trailing : .leading) {
                Capsule().fill(configuration.isOn ? LoomPalette.foreground : LoomPalette.elevated)
                    .overlay(Capsule().strokeBorder(configuration.isOn ? LoomPalette.foreground : LoomPalette.muted.opacity(0.4), lineWidth: 1))
                Circle().fill(configuration.isOn ? LoomPalette.background : LoomPalette.muted)
                    .frame(width: 15, height: 15)
                    .padding(3)
            }
            .frame(width: 37, height: 21)
            .animation(.easeInOut(duration: 0.16), value: configuration.isOn)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(title))
        .accessibilityValue(Text(configuration.isOn ? "On" : "Off"))
        .accessibilityAddTraits(configuration.isOn ? .isSelected : [])
    }
}

@MainActor
struct LoomMenuView: View {
    @StateObject private var ui = MenuPresentationState()
    @ObservedObject var model: LoomViewModel
    @ObservedObject private var discovery: DiscoveryService

    init(model: LoomViewModel) {
        self.model = model
        _discovery = ObservedObject(wrappedValue: model.discovery)
    }

    private var active: Bool { model.connectedDeviceName != nil }
    private var activeName: String {
        model.pairedDevices.first(where: { $0.fingerprint == model.connectedFingerprint })?.name
            ?? model.connectedDeviceName ?? model.pairedDeviceName ?? "Android"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 15) {
            header
            connectionCard
            VStack(alignment: .leading, spacing: 7) {
                SectionLabel(title: "Features")
                VStack(spacing: 0) {
                    FeatureToggle(title: "clip.", icon: "clipboard", isOn: model.clipboardEnabled,
                                  onToggle: { model.clipboardEnabled = $0 }, description: "Clipboard synchronization")
                    Divider().overlay(LoomPalette.border).padding(.horizontal, 12)
                    FeatureToggle(title: "notify.", icon: "bell", isOn: model.notificationEnabled,
                                  onToggle: { model.setNotificationEnabled($0) }, description: "Notification mirroring")
                }
                .modifier(LoomCard())
                if !model.notificationPermissionMessage.isEmpty {
                    Text(model.notificationPermissionMessage)
                        .font(.system(size: 11)).foregroundStyle(LoomPalette.muted)
                }
            }
            VStack(spacing: 0) {
                ActionRow(title: "Clipboard history", icon: "clock.arrow.circlepath") { model.showClipboardHistory = true }
                Divider().overlay(LoomPalette.border).padding(.horizontal, 12)
                ActionRow(title: "Devices", icon: "iphone") { ui.showDevices = true }
            }
            .modifier(LoomCard())
            footer
        }
        .padding(16)
        .frame(width: 342)
        .background(LoomPalette.background)
        .preferredColorScheme(.dark)
        .sheet(isPresented: $model.showPairing) {
            PairingView(onDismiss: { model.showPairing = false }, model: model)
        }
        .sheet(isPresented: $model.showClipboardHistory) {
            ClipboardHistoryView(model: model, onDismiss: { model.showClipboardHistory = false })
        }
        .sheet(isPresented: $model.showSettings) {
            SettingsView(model: model, onDismiss: { model.showSettings = false })
        }
        .sheet(isPresented: $ui.showDevices, onDismiss: {
            if ui.pairAfterDevices {
                ui.pairAfterDevices = false
                model.showPairing = true
            }
        }) {
            DevicesView(model: model, onDismiss: { ui.showDevices = false }, onPair: {
                ui.pairAfterDevices = true
                ui.showDevices = false
            })
        }
    }

    private var header: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 3) {
                Text("loom.").font(.system(size: 34, weight: .bold)).tracking(-2)
                    .foregroundStyle(LoomPalette.foreground)
                Text("your devices, in sync.").font(.system(size: 11)).foregroundStyle(LoomPalette.muted)
            }
            Spacer()
            Button { model.showSettings = true } label: {
                Image(systemName: "gearshape").font(.system(size: 16))
            }
            .buttonStyle(LoomQuietButton())
            .help("Settings")
            .accessibilityLabel("Settings")
        }
    }

    private var connectionCard: some View {
        VStack(alignment: .leading, spacing: 13) {
            HStack {
                SectionLabel(title: "Connection")
                Spacer()
                StatusPill(title: active ? "Connected" : model.pairedDevices.isEmpty ? "Not paired" : "Offline", active: active)
            }
            HStack(alignment: .top, spacing: 10) {
                VStack(spacing: 7) {
                    Tile(icon: "laptopcomputer", size: 50)
                    Text("This Mac").font(.system(size: 11)).foregroundStyle(LoomPalette.muted)
                }
                .frame(maxWidth: .infinity)
                HStack(spacing: 5) {
                    Rectangle().fill(LoomPalette.border).frame(height: 1)
                    Image(systemName: "link").font(.system(size: 18, weight: .medium))
                        .foregroundStyle(active ? LoomPalette.foreground : LoomPalette.muted)
                        .accessibilityHidden(true)
                    Rectangle().fill(LoomPalette.border).frame(height: 1)
                }
                .frame(maxWidth: 72)
                .frame(height: 50)
                VStack(spacing: 7) {
                    Tile(icon: "iphone", size: 50)
                    Text(activeName).font(.system(size: 11)).foregroundStyle(active ? LoomPalette.foreground : LoomPalette.muted)
                        .lineLimit(1).truncationMode(.middle)
                }
                .frame(maxWidth: .infinity)
            }
            if !active {
                Text(model.pairedDevices.isEmpty ? "Pair your Android to get started." : "Make sure both devices are on the same network.")
                    .font(.system(size: 11))
                    .foregroundStyle(LoomPalette.muted)
                    .fixedSize(horizontal: false, vertical: true)
                Button {
                    model.showPairing = true
                } label: {
                    Label("Pair a device", systemImage: "plus")
                }
                .buttonStyle(LoomPrimaryButton())
            }
        }
        .padding(13)
        .modifier(LoomCard())
    }

    private var footer: some View {
        HStack(spacing: 7) {
            Circle().fill(LoomPalette.muted).frame(width: 5, height: 5).accessibilityHidden(true)
            Text(discovery.status).font(.system(size: 10)).foregroundStyle(LoomPalette.muted)
            Spacer()
            Button { NSApplication.shared.terminate(nil) } label: {
                Label("Quit", systemImage: "power").font(.system(size: 11))
            }
            .buttonStyle(LoomQuietButton())
            .help("Quit loom")
        }
    }
}

private struct FeatureToggle: View {
    let title: String
    let icon: String
    let isOn: Bool
    let onToggle: (Bool) -> Void
    let description: String

    var body: some View {
        HStack(spacing: 10) {
            Tile(icon: icon)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.system(size: 14, weight: .semibold)).foregroundStyle(LoomPalette.foreground)
                Text(description).font(.system(size: 11)).foregroundStyle(LoomPalette.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 6)
            Toggle(title, isOn: Binding(get: { isOn }, set: onToggle))
                .toggleStyle(LoomSwitchStyle(title: title))
                .labelsHidden()
                .help(description)
        }
        .padding(11)
    }
}

private struct ActionRow: View {
    @StateObject private var ui = ActionRowPresentationState()
    let title: String
    let icon: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 10) {
                Image(systemName: icon).font(.system(size: 15)).frame(width: 23)
                Text(title).font(.system(size: 12, weight: .medium))
                Spacer()
                Image(systemName: "chevron.right").font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(LoomPalette.muted)
            }
            .foregroundStyle(LoomPalette.foreground)
            .padding(12)
            .background(ui.hovered ? LoomPalette.elevated : Color.clear, in: RoundedRectangle(cornerRadius: 9))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { ui.hovered = $0 }
    }
}

private struct SheetHeader: View {
    let title: String
    let onDismiss: () -> Void

    var body: some View {
        HStack {
            Text(title).font(.system(size: 20, weight: .semibold)).tracking(-0.6)
                .foregroundStyle(LoomPalette.foreground)
            Spacer()
            Button("Done", action: onDismiss)
                .font(.system(size: 12, weight: .medium))
                .buttonStyle(LoomQuietButton())
                .keyboardShortcut(.cancelAction)
        }
    }
}

private struct EmptyState: View {
    let icon: String
    let title: String
    let description: String
    var body: some View {
        VStack(spacing: 9) {
            Tile(icon: icon, size: 48)
            Text(title).font(.system(size: 13, weight: .semibold)).foregroundStyle(LoomPalette.foreground)
            Text(description).font(.system(size: 11)).foregroundStyle(LoomPalette.muted)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(20)
    }
}

@MainActor
struct PairingView: View {
    let onDismiss: () -> Void
    @ObservedObject var model: LoomViewModel
    @ObservedObject private var discovery: DiscoveryService

    init(onDismiss: @escaping () -> Void, model: LoomViewModel) {
        self.onDismiss = onDismiss
        self.model = model
        _discovery = ObservedObject(wrappedValue: model.discovery)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            SheetHeader(title: "Pair a device", onDismiss: onDismiss)
            HStack(spacing: 11) {
                Tile(icon: "laptopcomputer", size: 47)
                VStack(alignment: .leading, spacing: 4) {
                    Text(Host.current().localizedName ?? "Mac").font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(LoomPalette.foreground)
                    StatusPill(title: discovery.status, active: discovery.status == "Discoverable")
                }
                Spacer()
            }
            .padding(12)
            .modifier(LoomCard())
            Text("Open loom on Android, tap Pair a device, select this Mac and accept the request here.")
                .font(.system(size: 12)).foregroundStyle(LoomPalette.muted)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(17)
        .frame(width: 323)
        .background(LoomPalette.background)
        .preferredColorScheme(.dark)
    }
}

private struct DevicesView: View {
    @ObservedObject var model: LoomViewModel
    let onDismiss: () -> Void
    let onPair: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 13) {
            SheetHeader(title: "Devices", onDismiss: onDismiss)
            if model.pairedDevices.isEmpty {
                EmptyState(icon: "iphone", title: "No paired devices", description: "Pair your Android to begin syncing.")
                    .modifier(LoomCard())
            } else {
                ScrollView {
                    LazyVStack(spacing: 8) {
                        ForEach(model.pairedDevices, id: \.fingerprint) { device in
                            DeviceRow(device: device, connected: model.connectedFingerprint == device.fingerprint,
                                      onRename: { model.renameDevice(device.fingerprint, name: $0) },
                                      onForget: { model.forgetDevice(device.fingerprint) })
                        }
                    }
                }
                .frame(height: CGFloat(min(model.pairedDevices.count, 4)) * 68)
            }
            if model.connectedDeviceName == nil {
                Button(action: onPair) { Label("Pair a device", systemImage: "plus") }
                    .buttonStyle(LoomPrimaryButton())
            }
        }
        .padding(17)
        .frame(width: 323)
        .background(LoomPalette.background)
    }
}

private struct DeviceRow: View {
    @StateObject private var ui = DeviceRowPresentationState()
    let device: PairedDevice
    let connected: Bool
    let onRename: (String) -> Void
    let onForget: () -> Void


    var body: some View {
        HStack(spacing: 10) {
            Tile(icon: "iphone")
            VStack(alignment: .leading, spacing: 4) {
                Text(device.name).font(.system(size: 13, weight: .semibold)).foregroundStyle(LoomPalette.foreground)
                    .lineLimit(1)
                StatusPill(title: connected ? "Connected" : "Offline", active: connected)
            }
            Spacer()
            Menu {
                Button("Rename") { ui.name = device.name; ui.renameOpen = true }
                Button("Forget", role: .destructive) { ui.forgetOpen = true }
            } label: {
                Image(systemName: "ellipsis").font(.system(size: 14, weight: .semibold))
            }
            .menuStyle(.borderlessButton)
            .menuIndicator(.hidden)
            .fixedSize()
            .accessibilityLabel("Actions for \(device.name)")
        }
        .padding(10)
        .modifier(LoomCard(radius: 10))
        .sheet(isPresented: $ui.renameOpen) {
            VStack(alignment: .leading, spacing: 14) {
                Text("Rename device").font(.system(size: 18, weight: .semibold))
                TextField("Device name", text: $ui.name).textFieldStyle(.roundedBorder)
                HStack {
                    Button("Cancel") { ui.renameOpen = false }
                        .buttonStyle(LoomQuietButton()).keyboardShortcut(.cancelAction)
                    Spacer()
                    Button("Save") {
                        onRename(ui.name.trimmingCharacters(in: .whitespacesAndNewlines))
                        ui.renameOpen = false
                    }
                    .buttonStyle(LoomPrimaryButton())
                    .disabled(ui.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .keyboardShortcut(.defaultAction)
                }
            }
            .padding(17)
            .frame(width: 265)
            .background(LoomPalette.background)
        }
        .alert("Forget \(device.name)?", isPresented: $ui.forgetOpen) {
            Button("Cancel", role: .cancel) {}
            Button("Forget", role: .destructive, action: onForget)
        } message: {
            Text("You will need to pair this device again to sync.")
        }
    }
}

private struct ClipboardHistoryView: View {
    @StateObject private var ui = ClipboardHistoryPresentationState()
    @ObservedObject var model: LoomViewModel
    let onDismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 13) {
            SheetHeader(title: "Clipboard history", onDismiss: onDismiss)
            FeatureToggle(title: "Remember copied items", icon: "clock.arrow.circlepath", isOn: model.historyEnabled,
                          onToggle: { enabled in model.historyEnabled = enabled; ClipboardHistoryManager.shared.isEnabled = enabled },
                          description: "Save clipboard text locally")
                .modifier(LoomCard())
            if model.historyEnabled && !model.historyItems.isEmpty {
                HStack {
                    SectionLabel(title: "\(model.historyItems.count) saved items")
                    Spacer()
                    Button("Clear all") { ui.confirmClear = true }
                        .font(.system(size: 11))
                        .buttonStyle(LoomQuietButton())
                }
                ScrollView {
                    LazyVStack(spacing: 7) {
                        ForEach(model.historyItems) { item in HistoryRow(item: item) }
                    }
                }
                .frame(height: 280)
            } else {
                EmptyState(icon: "clipboard", title: model.historyEnabled ? "No copied items yet" : "History is off",
                           description: model.historyEnabled ? "Copied text will appear here." : "Enable history to remember new clipboard items.")
                    .modifier(LoomCard())
                if !model.historyEnabled && !model.historyItems.isEmpty {
                    Button("Clear saved history") { ui.confirmClear = true }
                        .buttonStyle(LoomQuietButton()).font(.system(size: 11))
                }
            }
        }
        .padding(17)
        .frame(width: 323)
        .background(LoomPalette.background)
        .onAppear { model.refreshClipboardHistory() }
        .onReceive(NotificationCenter.default.publisher(for: ClipboardHistoryManager.changed).receive(on: RunLoop.main)) { _ in
            model.refreshClipboardHistory()
        }
        .alert("Clear clipboard history?", isPresented: $ui.confirmClear) {
            Button("Cancel", role: .cancel) {}
            Button("Clear", role: .destructive) { ClipboardHistoryManager.shared.clearAll() }
        } message: {
            Text("All saved items on this Mac will be deleted.")
        }
    }
}

private struct HistoryRow: View {
    @StateObject private var ui = HistoryRowPresentationState()
    let item: ClipboardItem

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(item.text).font(.system(size: 12)).foregroundStyle(LoomPalette.foreground)
                .lineLimit(3).frame(maxWidth: .infinity, alignment: .leading)
            HStack(spacing: 3) {
                Text(item.timestamp, format: .dateTime.month().day().hour().minute())
                    .font(.system(size: 10)).foregroundStyle(LoomPalette.muted)
                Spacer()
                Button {
                    ClipboardHistoryManager.shared.copy(item)
                    ui.copied = true
                } label: {
                    Image(systemName: ui.copied ? "checkmark" : "doc.on.doc")
                }
                .buttonStyle(LoomQuietButton()).help(ui.copied ? "Copied" : "Copy").accessibilityLabel("Copy")
                Button { ClipboardHistoryManager.shared.delete(item) } label: {
                    Image(systemName: "trash")
                }
                .buttonStyle(LoomQuietButton()).help("Delete").accessibilityLabel("Delete")
            }
        }
        .padding(10)
        .modifier(LoomCard(radius: 10))
    }
}

private struct SettingsView: View {
    @ObservedObject var model: LoomViewModel
    let onDismiss: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 13) {
            SheetHeader(title: "Settings", onDismiss: onDismiss)
            SectionLabel(title: "Synchronization")
            VStack(spacing: 0) {
                FeatureToggle(title: "clip.", icon: "clipboard", isOn: model.clipboardEnabled,
                              onToggle: { model.clipboardEnabled = $0 }, description: "Clipboard synchronization")
                Divider().overlay(LoomPalette.border).padding(.horizontal, 12)
                FeatureToggle(title: "notify.", icon: "bell", isOn: model.notificationEnabled,
                              onToggle: { model.setNotificationEnabled($0) }, description: "Notification mirroring")
            }
            .modifier(LoomCard())
            if !model.notificationPermissionMessage.isEmpty {
                Text(model.notificationPermissionMessage).font(.system(size: 11)).foregroundStyle(LoomPalette.muted)
            }
            Text("Clipboard and notifications sync with your connected, trusted device.")
                .font(.system(size: 11)).foregroundStyle(LoomPalette.muted)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(17)
        .frame(width: 323)
        .background(LoomPalette.background)
    }
}

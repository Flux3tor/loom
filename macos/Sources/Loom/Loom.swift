import SwiftUI
import AppKit
import Combine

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
}

struct loomMenuView: View {
    @StateObject private var model = loomViewModel()
    @StateObject private var discovery = DiscoveryService()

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
        VStack(spacing: 14) {
            Image(systemName: "antenna.radiowaves.left.and.right")
                .font(.system(size: 30))
            
            Text("Pair a device")
                .font(.headline)
            
            Text(discovery.isAdvertising ? "Visible on your local network" : discovery.status)
                .font(.subheadline)
                .foregroundStyle(.secondary)

            Button("Close") {
                model.showPairing = false
            }
        }
        .padding(24)
        .frame(width: 260)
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
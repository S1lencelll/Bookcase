import SwiftUI
import StarReaderKit

@main
struct StarReaderApp: App {
    @StateObject private var services = NativeServices()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            ReaderContainer(services: services)
                .ignoresSafeArea()
                .onOpenURL { services.accept($0) }
                .onChange(of: phase) { value in
                    services.scene(active: value == .active)
                }
                .onAppear { services.start() }
        }
    }
}

private struct ReaderContainer: UIViewControllerRepresentable {
    let services: NativeServices
    func makeUIViewController(context: Context) -> UIViewController {
        let root = services.host.makeController()
        services.root = root
        return root
    }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

import SwiftUI
import UIKit
import AlfaShared

/// AlfaPOS Ofisiant: bütün ekranlar ortaq Kotlin modulundadır (Compose Multiplatform).
struct WaiterRoot: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosAppsKt.WaiterViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

@main
struct OfisiantApp: App {
    var body: some Scene {
        WindowGroup {
            // Klaviaturanı Compose özü idarə edir
            WaiterRoot().ignoresSafeArea(.keyboard)
        }
    }
}

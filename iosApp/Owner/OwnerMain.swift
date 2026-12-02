import SwiftUI
import UIKit
import AlfaShared

/// AlfaPOS Sahib: bütün ekranlar ortaq Kotlin modulundadır (Compose Multiplatform).
struct OwnerRoot: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosAppsKt.OwnerViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

@main
struct SahibApp: App {
    var body: some Scene {
        WindowGroup {
            // Klaviaturanı Compose özü idarə edir
            OwnerRoot().ignoresSafeArea(.keyboard)
        }
    }
}

// MacSwiftUICompatibility.swift
// Pepinillo — no-op SwiftUI shims for iOS-first shared views on native macOS.

import SwiftUI

#if os(macOS)

enum UIKeyboardType {
    case emailAddress
    case numberPad
}

enum TextInputAutocapitalization {
    case never
}

enum PepinilloNavigationBarTitleDisplayMode {
    case inline
}

extension ToolbarItemPlacement {
    static var topBarTrailing: ToolbarItemPlacement { .automatic }
}

extension View {
    func keyboardType(_ type: UIKeyboardType) -> some View {
        self
    }

    func textInputAutocapitalization(_ autocapitalization: TextInputAutocapitalization) -> some View {
        self
    }

    func navigationBarTitleDisplayMode(_ displayMode: PepinilloNavigationBarTitleDisplayMode) -> some View {
        self
    }
}
#endif

extension ToolbarItemPlacement {
    /// The button that closes a sheet: top right on iPhone and iPad, and bottom
    /// right on the Mac, where `.automatic` leaves it at the bottom left.
    static var sheetDone: ToolbarItemPlacement {
        #if os(macOS)
        .confirmationAction
        #else
        .topBarTrailing
        #endif
    }
}

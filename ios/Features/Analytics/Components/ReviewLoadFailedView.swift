// ReviewLoadFailedView.swift
// Pepinillo — Deep Work Companion for Apple

import SwiftUI

/// Weekly and Monthly Review when the sessions could not be read: without it
/// the screen kept its spinner forever (#1043).
struct ReviewLoadFailedView: View {
    let retry: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label(String(localized: "Couldn't load your review"), systemImage: "exclamationmark.triangle")
        } description: {
            Text(String(localized: "Your sessions are still saved. Try again in a moment."))
        } actions: {
            Button(action: retry) {
                Text(String(localized: "Try Again"))
                    .frame(minWidth: 120, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.bordered)
        }
        .padding(.top, 40)
    }
}

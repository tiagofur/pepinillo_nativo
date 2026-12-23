// MacDurationText.swift
// Pepinillo — native macOS duration label

import Foundation

/// "2h 15m", as on iPhone, iPad and Apple Watch. The system's abbreviated units
/// read as a sentence in Spanish ("2 h y 15 min"), too long for a figure.
func macDurationText(_ seconds: TimeInterval) -> String {
    let seconds = max(0, seconds)
    if seconds > 0, seconds < 60 { return "\(Int(seconds))s" }
    let total = Int(seconds) / 60
    let (hours, minutes) = (total / 60, total % 60)
    if hours == 0 { return "\(minutes)m" }
    return minutes > 0 ? "\(hours)h \(minutes)m" : "\(hours)h"
}

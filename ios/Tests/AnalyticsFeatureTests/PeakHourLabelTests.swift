import Foundation
import Testing
@testable import Pepinillo

@Suite("Peak hour label")
struct PeakHourLabelTests {
    @Test("Follows the clock of each region", arguments: [
        ("en_US", 9, "9 AM–11 AM"),
        ("en_US", 23, "11 PM–1 AM"),
        ("pt_BR", 9, "09:00–11:00"),
        ("pt_BR", 23, "23:00–01:00"),
    ])
    func followsRegion(locale: String, hour: Int, expected: String) {
        let text = PeakHourLabel.text(startHour: hour, locale: Locale(identifier: locale))
        // ICU writes a narrow no-break space before AM/PM.
        #expect(text.replacingOccurrences(of: "\u{202F}", with: " ") == expected)
    }
}

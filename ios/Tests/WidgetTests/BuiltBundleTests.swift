// BuiltBundleTests.swift
// PepinilloTests — what project.yml must put inside the built app
//
// Runs inside the host app, so it reads the bundles that were really built.

import Foundation
import Testing

@Suite("Built bundles")
struct BuiltBundleTests {

    /// iOS refuses to start any Live Activity without this key (#1178).
    @Test func appDeclaresLiveActivities() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "NSSupportsLiveActivities") as? Bool == true)
    }

    /// Each extension reads its texts from its own bundle, never from the app's (#1181).
    @Test(arguments: [
        "PlugIns/PepinilloWidgetExtension.appex",
        "PlugIns/PepinilloControlCenter.appex",
        "PlugIns/PepinilloShareExtension.appex",
        "Watch/PepinilloWatch.app",
        "Watch/PepinilloWatch.app/PlugIns/PepinilloWatchWidgetExtension.appex"
    ])
    func embeddedBundleIsTranslated(path: String) throws {
        let bundle = try #require(Bundle(url: Bundle.main.bundleURL.appending(path: path)))
        for language in ["en", "es", "pt"] {
            #expect(
                bundle.path(forResource: "Localizable", ofType: "strings", inDirectory: nil, forLocalization: language) != nil,
                "\(path) has no \(language) texts"
            )
        }
    }
}

// OnDeviceReportGenerator.swift
// Pepinillo — Deep Work Companion for Apple
//
// Generates AI-powered productivity reports using Apple Foundation Models
// (on-device, iOS 26+). Falls back gracefully when unavailable.

import Foundation
import NaturalLanguage
#if canImport(FoundationModels)
import FoundationModels
#endif

struct OnDeviceReportGenerator: Sendable {

    // MARK: - Availability

    func isAvailable() -> Bool {
        #if canImport(FoundationModels)
        if #available(iOS 26, macOS 26, *) {
            let model = SystemLanguageModel.default
            switch model.availability {
            case .available:
                return true
            default:
                return false
            }
        }
        #endif
        return false
    }

    // MARK: - Generate

    func generate(from payload: ReportPayload) async -> AIReportResponse? {
        #if canImport(FoundationModels)
        if #available(iOS 26, macOS 26, *) {
            // With nothing to analyze the model makes things up; the template does not.
            guard payload.summary.sessions > 0, isAvailable() else { return nil }
            return await generateWithFoundationModels(payload: payload)
        }
        #endif
        return nil
    }

    // MARK: - Foundation Models Implementation

    #if canImport(FoundationModels)
    @available(iOS 26, macOS 26, *)
    private func generateWithFoundationModels(payload: ReportPayload) async -> AIReportResponse? {
        do {
            let session = LanguageModelSession(
                instructions: """
                You are a productivity coach. You MUST write in \(Self.appLanguage).
                Address the person directly. Use only the data given: never invent numbers or causes.
                """
            )
            let generated = try await session.respond(
                to: buildPrompt(from: payload),
                generating: GeneratedReport.self
            ).content
            let report = generated.response
            return Self.isWritten(report, inLanguage: Self.appLanguageCode) ? report : nil
        } catch {
            return nil
        }
    }
    #endif

    // MARK: - Prompt

    /// The language the app is shown in, in English ("Spanish").
    static var appLanguage: String {
        Locale(identifier: "en").localizedString(forLanguageCode: appLanguageCode) ?? "English"
    }

    static var appLanguageCode: String {
        let localization = Bundle.main.preferredLocalizations.first ?? "en"
        return Locale(identifier: localization).language.languageCode?.identifier ?? "en"
    }

    /// The model sometimes answers part of the report in English. That one is
    /// discarded, and the template (always translated) is used.
    static func isWritten(_ report: AIReportResponse, inLanguage code: String) -> Bool {
        let groups = [report.highlights, report.insights.map(\.text), report.recommendations]
        return groups.filter { !$0.isEmpty }.allSatisfy { texts in
            let recognizer = NLLanguageRecognizer()
            recognizer.languageConstraints = [.english, .spanish, .portuguese]
            recognizer.processString(texts.joined(separator: ". "))
            return recognizer.dominantLanguage?.rawValue == code
        }
    }

    func buildPrompt(from payload: ReportPayload, language: String = appLanguage) -> String {
        let s = payload.summary
        let t = payload.trends
        let p = payload.patterns

        var topTasks = ""
        for (index, task) in payload.taskBreakdown.prefix(3).enumerated() {
            if index > 0 { topTasks += ", " }
            topTasks += "\(task.title) (\(Self.duration(task.focusMinutes)))"
        }

        let delta = t.focusMinutesDelta
        let comparison = delta == 0
            ? "same focus time as the previous \(payload.period)"
            : "\(Self.duration(abs(delta))) \(delta > 0 ? "MORE" : "LESS") focus time than the previous \(payload.period)"

        return """
        Write a brief, encouraging report of this \(payload.period) in \(language).

        - Total focus: \(Self.duration(s.totalFocusMinutes)), \(s.sessions) sessions (\(s.completedSessions) completed, \(Int((s.completionRate * 100).rounded()))%)
        - Comparison: \(comparison)
        - Peak hours: \(p.peakHours). Best day: \(p.bestDay)
        - Most used mode: \(FocusMode(rawValue: p.dominantMode)?.displayName ?? p.dominantMode)
        - Interruptions: \(s.interruptions)
        - Top tasks: \(topTasks.isEmpty ? "none" : topTasks)
        """
    }

    private static func duration(_ minutes: Int) -> String {
        minutes >= 60 ? "\(minutes / 60)h \(minutes % 60)m" : "\(minutes)m"
    }
}

// MARK: - Structured output

#if canImport(FoundationModels)
/// The model fills these fields; asking for JSON in the prompt made it copy
/// the example text into the report.
@available(iOS 26, macOS 26, *)
@Generable
private struct GeneratedReport {
    @Guide(description: "Short encouraging title")
    var title: String
    @Guide(description: "Facts from the data, one short sentence each", .count(3))
    var highlights: [String]
    @Guide(description: "One sentence about when or how the person focuses best")
    var pattern: String
    @Guide(description: "One sentence about what the person did well")
    var achievement: String
    @Guide(description: "One sentence about what could improve")
    var improvement: String
    @Guide(description: "Practical advice for the next period, one sentence each", .count(2))
    var recommendations: [String]

    var response: AIReportResponse {
        AIReportResponse(
            title: title,
            highlights: highlights,
            insights: [
                ReportInsight(category: "pattern", text: pattern),
                ReportInsight(category: "achievement", text: achievement),
                ReportInsight(category: "improvement", text: improvement),
            ],
            recommendations: recommendations
        )
    }
}
#endif

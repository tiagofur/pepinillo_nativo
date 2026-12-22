import Foundation
import Testing
@testable import Pepinillo

@Suite("On-device report")
struct OnDeviceReportPromptTests {
    private func payload(sessions: Int) -> ReportPayload {
        ReportPayload(
            period: "week",
            periodStart: "2026-12-16",
            periodEnd: "2026-12-22",
            summary: .init(
                totalFocusMinutes: sessions * 25,
                sessions: sessions,
                completedSessions: sessions,
                completionRate: 1,
                interruptions: 0,
                focusQualityScore: 100
            ),
            trends: .init(focusMinutesDelta: 0, sessionsDelta: 0, completionRateDelta: 0),
            patterns: .init(peakHours: "9:00-11:00", bestDay: "lunes", dominantMode: "pomodoro", avgPausesPerSession: 0),
            taskBreakdown: [],
            dailyDistribution: []
        )
    }

    @Test("Asks for the report in the language of the app")
    func asksForAppLanguage() {
        let prompt = OnDeviceReportGenerator().buildPrompt(from: payload(sessions: 27), language: "Spanish")
        #expect(prompt.contains("in Spanish"))
        #expect(prompt.contains("27 sessions"))
    }

    @Test("Does not ask the model when there is nothing to analyze")
    func skipsEmptyPeriods() async {
        #expect(await OnDeviceReportGenerator().generate(from: payload(sessions: 0)) == nil)
    }

    @Test("A report partly in another language is discarded")
    func rejectsMixedLanguages() {
        let spanish = AIReportResponse(
            title: "Gran semana",
            highlights: ["Completaste casi todas tus sesiones", "Tu mejor día fue el lunes"],
            insights: [ReportInsight(category: "pattern", text: "Te concentras mejor por la mañana")],
            recommendations: ["Reserva las mañanas para lo más difícil"]
        )
        let mixed = AIReportResponse(
            title: "Gran semana",
            highlights: ["You completed most of your sessions", "Monday was your best day"],
            insights: spanish.insights,
            recommendations: spanish.recommendations
        )
        #expect(OnDeviceReportGenerator.isWritten(spanish, inLanguage: "es"))
        #expect(!OnDeviceReportGenerator.isWritten(mixed, inLanguage: "es"))
        #expect(!OnDeviceReportGenerator.isWritten(spanish, inLanguage: "pt"))
    }
}

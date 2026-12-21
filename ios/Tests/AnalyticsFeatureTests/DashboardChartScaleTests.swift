// DashboardChartScaleTests.swift
// Pepinillo — #1131: an empty week must not draw full-height bars.

import Testing
@testable import Pepinillo

struct DashboardChartScaleTests {

    @Test("An empty week keeps the minimum domain and draws short stubs")
    func emptyWeekDrawsStubs() {
        let yMax = DashboardChartScale.yMax(minutes: Array(repeating: 0, count: 7))
        #expect(yMax == DashboardChartScale.minimumDomain)
        let stub = DashboardChartScale.barValue(minutes: 0, yMax: yMax)
        #expect(stub > 0)
        #expect(stub < Double(yMax) * 0.1)
    }

    @Test("A real week scales to its busiest day")
    func busyWeekScalesToMax() {
        #expect(DashboardChartScale.yMax(minutes: [0, 90, 25]) == 90)
        #expect(DashboardChartScale.barValue(minutes: 25, yMax: 90) == 25)
    }
}

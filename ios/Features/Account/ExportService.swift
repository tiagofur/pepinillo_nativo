// ExportService.swift
// Pepinillo — Deep Work Companion for Apple
//
// Pure value-type service that converts persistence DTOs into export files
// (CSV and PDF). All methods are static so they can be called from a
// background task without capturing self. Generated files are written to
// a unique temporary directory that callers own and must clean up.

import Foundation
import SwiftUI

// MARK: - Export Payload

/// Aggregated data fetched from persistence before generating files.
struct ExportPayload: Sendable {
    let tasks: [TaskItemDTO]
    let sessions: [SessionRecordDTO]
    let generatedAt: Date
    let dateRange: ExportDateRange
}

// MARK: - ExportService

enum ExportService {

    // MARK: - Temporary Directory

    /// Creates a fresh, unique temp directory for one export operation.
    /// Caller is responsible for deleting it after the share sheet dismisses.
    static func makeTempDirectory() throws -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pepinillo-export-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    /// Cleans up legacy export directories from the temporary directory.
    static func cleanLegacyExportDirectories() {
        let tempDir = FileManager.default.temporaryDirectory
        guard let urls = try? FileManager.default.contentsOfDirectory(at: tempDir, includingPropertiesForKeys: nil) else {
            return
        }
        for url in urls {
            if url.lastPathComponent.hasPrefix("pepinillo-export-") {
                try? FileManager.default.removeItem(at: url)
            }
        }
    }

    /// Dated, so exporting again to the same folder keeps the earlier files.
    private static func fileName(_ kind: String, _ ext: String, _ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd_HHmmss"
        return "pepinillo_\(kind)_\(formatter.string(from: date)).\(ext)"
    }

    // MARK: - CSV Generation

    /// Generates CSV file(s) for the given payload and returns their URLs.
    /// If both tasks and sessions are requested they are written as separate files.
    static func generateCSV(
        payload: ExportPayload,
        directory: URL
    ) throws -> [URL] {
        var urls: [URL] = []

        if !payload.tasks.isEmpty {
            let url = directory.appendingPathComponent(fileName("tasks", "csv", payload.generatedAt))
            let csv = buildTasksCSV(tasks: payload.tasks)
            try csv.write(to: url, atomically: true, encoding: .utf8)
            urls.append(url)
        }

        if !payload.sessions.isEmpty {
            let url = directory.appendingPathComponent(fileName("sessions", "csv", payload.generatedAt))
            let csv = buildSessionsCSV(sessions: payload.sessions)
            try csv.write(to: url, atomically: true, encoding: .utf8)
            urls.append(url)
        }

        return urls
    }

    // MARK: - Tasks CSV

    static func buildTasksCSV(tasks: [TaskItemDTO]) -> String {
        var lines: [String] = []

        // Header
        lines.append(csvRow([
            "title", "notes", "status", "priority", "energy",
            "due_date", "completed_at", "estimated_pomodoros", "completed_pomodoros",
            "subtasks_completed", "subtasks_total", "recurrence_rule", "created_at"
        ]))

        let df = ISO8601DateFormatter()

        for task in tasks {
            lines.append(csvRow([
                task.title,
                task.notes ?? "",
                task.isCompleted ? "completed" : "pending",
                task.priority.displayName,
                task.energyLevel.displayName,
                task.dueDate.map { df.string(from: $0) } ?? "",
                task.completedAt.map { df.string(from: $0) } ?? "",
                String(task.estimatedPomodoros),
                String(task.completedPomodoros),
                String(task.subtasksCompleted),
                String(task.subtasksTotal),
                task.recurrenceRule ?? "",
                df.string(from: task.createdAt)
            ]))
        }

        return lines.joined(separator: "\n")
    }

    // MARK: - Sessions CSV

    static func buildSessionsCSV(sessions: [SessionRecordDTO]) -> String {
        var lines: [String] = []

        // Header
        lines.append(csvRow([
            "date", "mode", "phase", "duration_minutes", "completed",
            "interruptions", "pause_count", "total_pause_minutes",
            "satisfaction_rating", "journal_note"
        ]))

        let df = ISO8601DateFormatter()

        for session in sessions {
            let durationMinutes = String(format: "%.1f", session.actualDuration / 60)
            let pauseMinutes = String(format: "%.1f", session.totalPauseDuration / 60)
            lines.append(csvRow([
                df.string(from: session.startedAt),
                session.mode,
                session.phase,
                durationMinutes,
                session.wasCompleted ? "yes" : "no",
                String(session.interruptions),
                String(session.pauseCount),
                pauseMinutes,
                session.satisfactionRating.map(String.init) ?? "",
                session.journalNote ?? ""
            ]))
        }

        return lines.joined(separator: "\n")
    }

    // MARK: - CSV Escaping

    /// Wraps a single cell value in quotes if needed and escapes internal quotes.
    /// RFC 4180 compliant: comma, newline, or double-quote forces quoting.
    static func csvEscape(_ value: String) -> String {
        let needsQuotes = value.contains(",") || value.contains("\"")
            || value.contains("\n") || value.contains("\r")
        if needsQuotes {
            let escaped = value.replacingOccurrences(of: "\"", with: "\"\"")
            return "\"\(escaped)\""
        }
        return value
    }

    /// Joins escaped cell values with commas.
    static func csvRow(_ values: [String]) -> String {
        values.map { csvEscape($0) }.joined(separator: ",")
    }

    // MARK: - PDF Generation

    /// Generates a PDF report and returns its URL.
    @MainActor
    static func generatePDF(
        payload: ExportPayload,
        directory: URL
    ) async throws -> URL {
        let url = directory.appendingPathComponent(fileName("report", "pdf", payload.generatedAt))
        // US Letter, in points at 72 dpi.
        var pageRect = CGRect(x: 0, y: 0, width: 612, height: 792)
        let margin: CGFloat = 48
        let contentWidth = pageRect.width - margin * 2

        let blocks = ExportReport(payload: payload).blocks
        let renderers = blocks.map { block in
            ImageRenderer(
                content: block.view
                    .frame(width: contentWidth, alignment: .leading)
                    .environment(\.colorScheme, .light)
            )
        }
        var heights: [CGFloat] = []
        for renderer in renderers {
            var height: CGFloat = 0
            renderer.render { size, _ in height = size.height }
            guard height > 0 else { throw ExportError.pdfRenderFailed }
            heights.append(height)
        }
        let pages = paginate(
            heights: heights,
            keepsWithNext: blocks.map(\.keepsWithNext),
            pageHeight: pageRect.height - margin * 2
        )

        // Core Graphics, not UIKit: the Mac app draws the same report.
        guard let context = CGContext(url as CFURL, mediaBox: &pageRect, nil) else {
            throw ExportError.pdfRenderFailed
        }
        for page in pages {
            context.beginPDFPage(nil)
            // The page starts at the bottom left, as SwiftUI's drawing does.
            var top = pageRect.height - margin
            for index in page {
                renderers[index].render { size, draw in
                    context.saveGState()
                    context.translateBy(x: margin, y: top - size.height)
                    draw(context)
                    context.restoreGState()
                }
                top -= heights[index]
            }
            context.endPDFPage()
        }
        context.closePDF()
        guard FileManager.default.fileExists(atPath: url.path) else {
            throw ExportError.pdfRenderFailed
        }
        return url
    }

    /// Splits blocks into pages (as indices) without cutting any. A block that keeps
    /// with the next one moves to the new page together with it.
    static func paginate(
        heights: [CGFloat],
        keepsWithNext: [Bool],
        pageHeight: CGFloat
    ) -> [[Int]] {
        var pages: [[Int]] = []
        var page: [Int] = []
        var used: CGFloat = 0
        for index in heights.indices {
            var needed = heights[index]
            var last = index
            while keepsWithNext[last], last + 1 < heights.count {
                last += 1
                needed += heights[last]
            }
            if used + needed > pageHeight, !page.isEmpty {
                pages.append(page)
                page = []
                used = 0
            }
            page.append(index)
            used += heights[index]
        }
        if !page.isEmpty { pages.append(page) }
        return pages
    }
}

// MARK: - Export Errors

enum ExportError: LocalizedError {
    case noDataSelected
    case noDataInRange
    case pdfRenderFailed
    case writeFailed(Error)

    var errorDescription: String? {
        switch self {
        case .noDataSelected:
            return String(localized: "export.error.no_data_selected",
                          defaultValue: "Please select at least one data type to export.")
        case .noDataInRange:
            return String(localized: "export.error.no_data_in_range",
                          defaultValue: "No tasks or sessions found in the selected date range.")
        case .pdfRenderFailed:
            return String(localized: "export.error.pdf_render_failed",
                          defaultValue: "Could not render the PDF. Please try again.")
        case .writeFailed(let underlying):
            return String(localized: "export.error.write_failed",
                          defaultValue: "Failed to write export file: \(underlying.localizedDescription)")
        }
    }
}

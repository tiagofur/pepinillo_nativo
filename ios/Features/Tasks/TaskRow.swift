// TaskRow.swift
// Pepinillo — Deep Work Companion for Apple
//
// Reusable task row used in PlanTaskList and any other task list surfaces.

import SwiftUI
import ComposableArchitecture

// MARK: - Task Row

struct TaskRow: View, Equatable {
    let task: TaskListFeature.TaskItemState
    let onTap: () -> Void
    let onComplete: () -> Void
    let onStartFocus: () -> Void
    var onScheduledForTodayToggled: (() -> Void)?
    var onPlannedDateChanged: ((Date?) -> Void)?
    var onPickDateTapped: (() -> Void)?
    var onEnergyChanged: ((EnergyLevel) -> Void)?
    var onRecurrenceChanged: ((String?) -> Void)?
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    var onPaywallTapped: (() -> Void)?
    var isProUser: Bool = false
    /// The task open in the detail pane beside the list (iPad).
    var isSelected: Bool = false

    // Equatable by visual state only (issue #81). Closures are intentionally
    // ignored: they change identity on every parent re-render but do not affect
    // what the row draws, so skipping the re-render when `task` is unchanged is
    // correct and avoids re-running chipData/Calendar math per row.
    nonisolated static func == (lhs: TaskRow, rhs: TaskRow) -> Bool {
        lhs.task == rhs.task && lhs.isProUser == rhs.isProUser && lhs.isSelected == rhs.isSelected
    }

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 0) {
                // Priority color bar — calm leading indicator replacing text prefixes
                priorityBar

                HStack(spacing: 12) {
                    completionButton
                    taskInfo
                        .frame(maxWidth: .infinity, alignment: .leading)
                    if !task.isCompleted {
                        focusButton
                    }
                }
                // Completion celebration (#1039 S1): strikethrough, tint and the
                // check's replace+bounce animate when `isCompleted` flips; the
                // list's smooth animation then plays the exit.
                .conditionalAnimation(MotionTokens.snappy, value: task.isCompleted)
                // The 44pt buttons at both ends already carry their own margin.
                .padding(.horizontal, 8)
                .padding(.vertical, 12)
            }
            .background(isSelected ? Color.accentColor.opacity(0.14) : cardBackgroundTint)
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .stroke(isSelected ? Color.accentColor : cardBorderColor, lineWidth: isSelected ? 2 : 1)
            )
            .shadow(
                color: cardShadowColor,
                radius: cardShadowRadius,
                x: 0,
                y: cardShadowOffsetY
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .contextMenu {
            // Energy level
            Menu {
                ForEach(EnergyLevel.allCases, id: \.self) { level in
                    Button {
                        onEnergyChanged?(level)
                    } label: {
                        Label(level.displayName, systemImage: level.icon)
                    }
                }
            } label: {
                Label(String(localized: "Energy Level"), systemImage: "bolt")
            }

            // «Planificar para…» (issue #991 S4) — the swipe keeps the one-tap
            // Today shortcut; the menu carries the full choice here.
            if let onPlannedDateChanged {
                TaskPlanningMenu(
                    plannedDate: task.plannedDate,
                    onChange: { onPlannedDateChanged($0) },
                    onPickDate: onPickDateTapped
                ) {
                    Label(
                        String(localized: "Schedule for…"),
                        systemImage: "calendar.badge.clock"
                    )
                }
            } else {
                Button {
                    onScheduledForTodayToggled?()
                } label: {
                    Label(
                        task.scheduledForToday
                            ? String(localized: "Remove from Today")
                            : String(localized: "Add to Today"),
                        systemImage: task.scheduledForToday ? "minus.circle" : "bolt.circle.fill"
                    )
                }
            }

            // Recurrence — Pro-gated in list context menu (issue #181)
            if isProUser {
                Menu {
                    ForEach(RecurrencePreset.allCases, id: \.self) { preset in
                        Button {
                            onRecurrenceChanged?(preset.rawValue)
                        } label: {
                            Label(preset.displayName, systemImage: preset.icon)
                        }
                    }
                    if task.recurrenceRule != nil {
                        Divider()
                        Button(role: .destructive) {
                            onRecurrenceChanged?(nil)
                        } label: {
                            Label(String(localized: "Remove Recurrence"), systemImage: "xmark")
                        }
                    }
                } label: {
                    Label(String(localized: "Repeat"), systemImage: "arrow.clockwise")
                }
            } else if task.recurrenceRule != nil {
                Button(role: .destructive) {
                    onRecurrenceChanged?(nil)
                } label: {
                    Label(String(localized: "Remove Recurrence"), systemImage: "xmark")
                }
            } else {
                Button {
                    onPaywallTapped?()
                } label: {
                    Label(String(localized: "Set Repeat (Pepinillo+)"), systemImage: "lock")
                }
            }

            Divider()

            Button {
                onStartFocus()
            } label: {
                Label(String(localized: "Start Focus"), systemImage: "play.circle")
                    .frame(minWidth: 44, minHeight: 44)  // HIG 44pt minimum (issue #90)
                    .contentShape(Rectangle())
            }
            .disabled(task.isCompleted)
        }
    }

    // MARK: - Row Subviews

    private var completionButton: some View {
        Button(action: {
            onComplete()
            // Success chord only on the completing stroke, not on un-completing (#1039 S2).
            if !task.isCompleted {
                HapticManager.notification(.success)
            }
        }) {
            Image(systemName: task.isCompleted ? "checkmark.circle.fill" : "circle")
                .font(.title3)
                .foregroundStyle(checkboxColor)
                .contentTransition(.symbolEffect(.replace))
                // Completion micro-celebration: single bounce on the check.
                .symbolEffect(.bounce, value: task.isCompleted)
                .frame(minWidth: 44, minHeight: 44)  // HIG 44pt minimum (issue #90)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(task.isCompleted
            ? String(localized: "Mark as incomplete")
            : String(localized: "Mark as complete"))
    }

    private var taskInfo: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(task.title)
                .font(.body)
                .strikethrough(task.isCompleted)
                .foregroundStyle(task.isCompleted ? .secondary : .primary)
                .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 2)

            // Metadata chip (single — see chip priority logic)
            metadataChip
        }
    }

    /// Single metadata chip — chip priority:
    ///   1. Dates: overdue / due today, postponed, planned day, deadline
    ///   2. Today flag
    ///   3. Recurrence
    ///   4. Energy level
    @ViewBuilder
    private var metadataChip: some View {
        // 1. Energy level if set (non-default detection: always show — energy is core)
        let chipContent = chipData
        if let (label, icon, color) = chipContent {
            // Not a Label: a List gives its icon a wide column, far from the text.
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .accessibilityHidden(true)
                Text(label)
                    .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
            }
            .font(.caption2)
            .foregroundStyle(color)
        }
    }

    /// Returns (label, icon, color) for the single metadata chip, or nil.
    var chipData: (String, String, Color)? {
        // 1. Energy level (always the primary differentiator)
        let energy = task.energyLevel
        // Show energy chip always (all tasks have an energy level)
        let energyChip: (String, String, Color) = (energy.displayName, energy.icon, energy.color)

        // 2. Due date — overrides energy when task is overdue or due today
        if let due = task.dueDate {
            let cal = Calendar.current
            let isOverdue = due < cal.startOfDay(for: .now) && !task.isCompleted
            let isToday = cal.isDateInToday(due) && !task.isCompleted
            if isOverdue {
                return (String(localized: "Overdue"), "calendar", .red)
            }
            if isToday {
                return (String(localized: "Due today"), "calendar", .orange)
            }
        }

        // 2b. «Pospuesta · <día original>» (S6, brief): keeps the stale plan
        // visible with its original day.
        if !task.isCompleted, let planned = task.plannedDate,
           planned < Calendar.current.startOfDay(for: .now) {
            let day = planned.formatted(.dateTime.weekday(.abbreviated))
            return ("\(String(localized: "Postponed")) · \(day)", "arrow.uturn.left", .orange)
        }

        // 2c. Future plan: show the chosen day, which Próximas goes by, and the
        // deadline when it is another day (#1024).
        if let dates = TaskPlanning.upcomingDates(
            plannedDate: task.plannedDate, dueDate: task.dueDate,
            scheduledForToday: task.scheduledForToday, isCompleted: task.isCompleted
        ), task.dueDate == nil || dates.due != nil {
            let day = dates.planned.formatted(.dateTime.weekday(.abbreviated).day())
            let label = dates.due.map { "\(day) · \(taskDueValueText($0))" } ?? day
            return (label, "calendar", .secondary)
        }

        // 2d. Any other future deadline, as on Mac and Android (#1024). A plan
        // for that same day lands here too: one date, and it is the deadline.
        if !task.isCompleted, let due = task.dueDate {
            return (taskDueValueText(due), "calendar", .secondary)
        }

        // 3. No dates: today's flag, then recurrence
        if task.dueDate == nil {
            // Due-today via scheduledForToday toggle (no explicit date)
            if task.scheduledForToday {
                return (String(localized: "Today"), "bolt.fill", .green)
            }
            // Recurring
            if let rule = task.recurrenceRule, let preset = RecurrencePreset.from(rule: rule) {
                return (preset.displayName, preset.icon, .teal)
            }
        }

        return energyChip
    }

    /// Slim leading color bar (≈4 pt wide) colored by priority.
    /// Hidden (zero width) when priority is .none so the row layout is unchanged.
    @ViewBuilder
    private var priorityBar: some View {
        if let barColor = priorityBarColor {
            barColor
                .frame(width: 4)
                .accessibilityHidden(true)
        }
    }

    private var priorityBarColor: Color? {
        guard !task.isCompleted else { return nil }
        switch task.priority {
        case .high:   return .red
        case .medium: return .orange
        case .low:    return .blue
        case .none:   return nil
        }
    }

    private var focusButton: some View {
        Button(action: onStartFocus) {
            Image(systemName: "play.circle")
                .font(.title3)
                .foregroundStyle(.tint)
                .frame(minWidth: 44, minHeight: 44)  // HIG 44pt — matches completionButton (issue #90)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(String(localized: "Start focus session with this task"))
    }

    // MARK: - Helpers

    private var isOverdue: Bool {
        guard !task.isCompleted, let due = task.dueDate else { return false }
        return due < Calendar.current.startOfDay(for: .now)
    }

    private var isDueToday: Bool {
        guard !task.isCompleted, let due = task.dueDate else { return false }
        return Calendar.current.isDateInToday(due)
    }

    private var cardBackgroundTint: Color {
        if task.isCompleted {
            return Color.clear
        } else if isOverdue {
            return Color.red.opacity(0.04)
        } else if isDueToday {
            return Color.orange.opacity(0.04)
        } else if !task.isCompleted, let planned = task.plannedDate,
                  planned < Calendar.current.startOfDay(for: .now) {
            return Color.orange.opacity(0.04)
        } else if task.scheduledForToday {
            return Color.green.opacity(0.04)
        } else {
            return Color.clear
        }
    }

    private var cardBorderColor: Color {
        if task.isCompleted {
            return Color.pepinilloSeparator.opacity(0.15)
        } else if isOverdue {
            return Color.red.opacity(0.35)
        } else if isDueToday {
            return Color.orange.opacity(0.35)
        } else if task.scheduledForToday {
            return Color.green.opacity(0.35)
        } else {
            return Color.pepinilloSeparator.opacity(0.2)
        }
    }

    private var cardShadowColor: Color {
        if task.isCompleted {
            return .primary.opacity(0.01)
        } else {
            return .primary.opacity(0.05)
        }
    }

    private var cardShadowRadius: CGFloat {
        // Active rows keep a soft lift; lighter than the original 5 so long
        // lists stay quiet (design-excellence pass #761).
        task.isCompleted ? 1 : 4
    }

    private var cardShadowOffsetY: CGFloat {
        task.isCompleted ? 0.5 : 2
    }

    private var checkboxColor: Color {
        if task.isCompleted {
            return .green
        }
        switch task.priority {
        case .high:
            return .red
        case .medium:
            return .orange
        case .low:
            return .blue
        case .none:
            return .secondary
        }
    }
}

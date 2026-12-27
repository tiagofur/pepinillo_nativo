using System;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace Pepinillo.Core.Migrations
{
    /// <inheritdoc />
    public partial class AddDesktopParitySettings : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<string>(
                name: "AppearanceMode",
                table: "UserSettings",
                type: "TEXT",
                maxLength: 16,
                nullable: false,
                defaultValue: "");

            migrationBuilder.AddColumn<bool>(
                name: "CelebrateStreakRecords",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: true);

            migrationBuilder.AddColumn<bool>(
                name: "DailyReminderEnabled",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: false);

            migrationBuilder.AddColumn<int>(
                name: "DailyReminderMinutes",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: 540);

            migrationBuilder.AddColumn<string>(
                name: "DefaultSection",
                table: "UserSettings",
                type: "TEXT",
                maxLength: 16,
                nullable: false,
                defaultValue: "Focus");

            migrationBuilder.AddColumn<bool>(
                name: "KeepScreenOn",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: true);

            migrationBuilder.AddColumn<int>(
                name: "LastCelebratedStreak",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: 0);

            migrationBuilder.AddColumn<string>(
                name: "OpenWindowHotkey",
                table: "UserSettings",
                type: "TEXT",
                maxLength: 64,
                nullable: false,
                defaultValue: "Ctrl+Alt+P");

            migrationBuilder.AddColumn<bool>(
                name: "PlayCompletionSound",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: true);

            migrationBuilder.AddColumn<string>(
                name: "QuickCaptureHotkey",
                table: "UserSettings",
                type: "TEXT",
                maxLength: 64,
                nullable: false,
                defaultValue: "Ctrl+Alt+T");

            migrationBuilder.AddColumn<bool>(
                name: "ShowJournalAfterSession",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: true);

            migrationBuilder.AddColumn<string>(
                name: "StopHotkey",
                table: "UserSettings",
                type: "TEXT",
                maxLength: 64,
                nullable: false,
                defaultValue: "Ctrl+Alt+X");

            migrationBuilder.AddColumn<bool>(
                name: "UsageStatisticsEnabled",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: false);

            migrationBuilder.AddColumn<bool>(
                name: "WeeklyRecapEnabled",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: false);

            migrationBuilder.AddColumn<bool>(
                name: "ZenMode",
                table: "UserSettings",
                type: "INTEGER",
                nullable: false,
                defaultValue: false);

            migrationBuilder.AddColumn<DateTime>(
                name: "CompletedAt",
                table: "TaskItems",
                type: "TEXT",
                nullable: true);

            migrationBuilder.AddColumn<int>(
                name: "SortOrder",
                table: "TaskItems",
                type: "INTEGER",
                nullable: false,
                defaultValue: 0);

            migrationBuilder.CreateIndex(
                name: "IX_TaskItems_DueDate",
                table: "TaskItems",
                column: "DueDate");

            // The old defaults never registered: Windows owns these chords.
            migrationBuilder.Sql("UPDATE UserSettings SET PlayPauseHotkey = 'Ctrl+Alt+F' WHERE PlayPauseHotkey = 'Win+Shift+P';");
            migrationBuilder.Sql("UPDATE UserSettings SET SkipHotkey = 'Ctrl+Alt+S' WHERE SkipHotkey = 'Win+Shift+S';");
            migrationBuilder.Sql("UPDATE UserSettings SET MiniTimerHotkey = 'Ctrl+Alt+M' WHERE MiniTimerHotkey = 'Win+Shift+M';");
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropIndex(
                name: "IX_TaskItems_DueDate",
                table: "TaskItems");

            migrationBuilder.DropColumn(
                name: "AppearanceMode",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "CelebrateStreakRecords",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "DailyReminderEnabled",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "DailyReminderMinutes",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "DefaultSection",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "KeepScreenOn",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "LastCelebratedStreak",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "OpenWindowHotkey",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "PlayCompletionSound",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "QuickCaptureHotkey",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "ShowJournalAfterSession",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "StopHotkey",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "UsageStatisticsEnabled",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "WeeklyRecapEnabled",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "ZenMode",
                table: "UserSettings");

            migrationBuilder.DropColumn(
                name: "CompletedAt",
                table: "TaskItems");

            migrationBuilder.DropColumn(
                name: "SortOrder",
                table: "TaskItems");
        }
    }
}

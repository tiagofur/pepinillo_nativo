using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.EntityFrameworkCore;
using Pepinillo.Core.Data;
using Pepinillo.Core.Models;
using Pepinillo.Core.Utilities;

namespace Pepinillo.Core.Services;

public sealed class FocusStatisticsService : IFocusStatisticsService
{
    private const int WeeksInYear = 52;

    private readonly PepinilloDbContext _db;

    public FocusStatisticsService(PepinilloDbContext db)
    {
        _db = db;
    }

    public async Task<FocusStatistics> GetAsync(StatisticsRange range, DateTime? utcNow = null)
    {
        var today = LocalDay.Of(utcNow ?? DateTime.UtcNow);
        var (step, count) = range switch
        {
            StatisticsRange.Week => (1, 7),
            StatisticsRange.Month => (1, 30),
            _ => (7, WeeksInYear)
        };

        var first = step == 7
            ? LocalDay.WeekStart(today).AddDays(-7 * (count - 1))
            : today.AddDays(-(count - 1));
        var end = first.AddDays(step * count);
        var previousFirst = first.AddDays(-step * count);

        var startUtc = LocalDay.StartUtc(previousFirst);
        var endUtc = LocalDay.StartUtc(end);
        var rows = await _db.FocusSessions
            .AsNoTracking()
            .Where(s => s.IsCompleted && s.ElapsedSeconds > 0 && s.StartedAt >= startUtc && s.StartedAt < endUtc)
            .Select(s => new { s.StartedAt, s.ElapsedSeconds, s.Mode })
            .ToListAsync();

        var sessions = rows.Select(r => (Day: LocalDay.Of(r.StartedAt), r.ElapsedSeconds, r.Mode)).ToList();
        var current = sessions.Where(s => s.Day >= first).ToList();
        var perDay = current
            .GroupBy(s => s.Day)
            .ToDictionary(g => g.Key, g => (Seconds: g.Sum(s => s.ElapsedSeconds), Count: g.Count()));

        var buckets = new List<FocusBucket>(count);
        for (var i = 0; i < count; i++)
        {
            var start = first.AddDays(i * step);
            var stop = start.AddDays(step);
            var days = perDay.Where(d => d.Key >= start && d.Key < stop).Select(d => d.Value).ToList();
            buckets.Add(new FocusBucket(
                start,
                stop,
                days.Sum(d => d.Seconds),
                days.Sum(d => d.Count),
                IsCurrent: today >= start && today < stop));
        }

        var modes = current
            .GroupBy(s => s.Mode)
            .Select(g => new ModeBreakdownItem
            {
                Mode = g.Key,
                TotalSeconds = g.Sum(s => s.ElapsedSeconds),
                SessionCount = g.Count()
            })
            .OrderByDescending(m => m.TotalSeconds)
            .ToList();
        var total = current.Sum(s => s.ElapsedSeconds);
        foreach (var mode in modes)
            mode.FractionOfMax = (double)mode.TotalSeconds / modes[0].TotalSeconds;

        var completedFrom = LocalDay.StartUtc(first);
        var tasksCompleted = await _db.TaskItems.CountAsync(t =>
            t.IsCompleted && t.ParentTaskId == null
            && t.CompletedAt >= completedFrom && t.CompletedAt < endUtc);

        var best = perDay.OrderByDescending(d => d.Value.Seconds).ThenByDescending(d => d.Key).FirstOrDefault();
        return new FocusStatistics(
            range,
            buckets,
            modes,
            total,
            sessions.Where(s => s.Day < first).Sum(s => s.ElapsedSeconds),
            current.Count,
            perDay.Count,
            tasksCompleted,
            perDay.Count == 0 ? null : best.Key,
            best.Value.Seconds);
    }
}

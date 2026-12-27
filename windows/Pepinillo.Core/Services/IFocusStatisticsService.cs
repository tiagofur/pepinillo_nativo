using System;
using System.Threading.Tasks;
using Pepinillo.Core.Models;

namespace Pepinillo.Core.Services;

/// <summary>Chart-ready focus totals over local calendar days.</summary>
public interface IFocusStatisticsService
{
    Task<FocusStatistics> GetAsync(StatisticsRange range, DateTime? utcNow = null);
}

package postgres

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"sort"
	"strings"
	"time"

	"github.com/google/uuid"
	"gorm.io/gorm"
	"gorm.io/gorm/clause"

	"pepinillo/backend/internal/domain"
	"pepinillo/backend/internal/ports"
)

type FocusRepository struct {
	db *gorm.DB
}

func NewFocusRepository(db *gorm.DB) *FocusRepository {
	return &FocusRepository{db: db}
}

func (r *FocusRepository) GetConfig(ctx context.Context, userID string) (*domain.FocusConfig, error) {
	var cfg domain.FocusConfig
	err := r.db.WithContext(ctx).Where("user_id = ?", userID).First(&cfg).Error
	if errors.Is(err, gorm.ErrRecordNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &cfg, nil
}

func (r *FocusRepository) UpsertConfig(ctx context.Context, config *domain.FocusConfig) error {
	return r.db.WithContext(ctx).Save(config).Error
}

func (r *FocusRepository) UpsertStats(ctx context.Context, stats *domain.FocusStats) error {
	return r.db.WithContext(ctx).Transaction(func(tx *gorm.DB) error {
		var existing domain.FocusStats
		err := tx.Where("user_id = ? AND date = ?", stats.UserID, stats.Date.Format("2006-01-02")).First(&existing).Error
		if err == nil {
			// Trusted lookup hit: use the server-assigned ID.
			stats.ID = existing.ID
		} else if errors.Is(err, gorm.ErrRecordNotFound) {
			// Lookup missed: never trust a client-supplied ID, force INSERT so
			// Save cannot overwrite another user's stats row by PK.
			stats.ID = 0
		} else {
			return err
		}
		return tx.Save(stats).Error
	})
}

func (r *FocusRepository) ListStatsByRange(ctx context.Context, userID string, from, to time.Time) ([]domain.FocusStats, error) {
	var stats []domain.FocusStats
	err := r.db.WithContext(ctx).
		Where("user_id = ? AND date BETWEEN ? AND ?", userID, from.Format("2006-01-02"), to.Format("2006-01-02")).
		Order("date ASC").
		Find(&stats).Error
	if err != nil {
		return nil, err
	}
	return stats, nil
}

func (r *FocusRepository) InsertSession(ctx context.Context, session *domain.FocusSession) error {
	return r.db.WithContext(ctx).Transaction(func(tx *gorm.DB) error {
		// IDOR guard: when the client supplies a session ID, verify any
		// existing row belongs to the same user before Save-by-PK.
		if session.ID != "" {
			var existing domain.FocusSession
			err := tx.Where("id = ?", session.ID).First(&existing).Error
			if err == nil && existing.UserID != session.UserID {
				return gorm.ErrRecordNotFound
			} else if err != nil && !errors.Is(err, gorm.ErrRecordNotFound) {
				return err
			}
		}
		return tx.Save(session).Error
	})
}

func (r *FocusRepository) ListSessionsByTask(ctx context.Context, userID string, taskID int) ([]domain.FocusSession, error) {
	var sessions []domain.FocusSession
	err := r.db.WithContext(ctx).
		Where("user_id = ? AND task_id = ?", userID, taskID).
		Order("started_at DESC").
		Find(&sessions).Error
	if err != nil {
		return nil, err
	}
	return sessions, nil
}

func (r *FocusRepository) ListSessionsByRange(ctx context.Context, userID string, from, to time.Time) ([]domain.FocusSession, error) {
	var sessions []domain.FocusSession
	err := r.db.WithContext(ctx).
		Where("user_id = ? AND started_at BETWEEN ? AND ?", userID, from, to).
		Order("started_at DESC").
		Find(&sessions).Error
	if err != nil {
		return nil, err
	}
	return sessions, nil
}

func (r *FocusRepository) UpdateSession(ctx context.Context, session *domain.FocusSession) error {
	return r.db.WithContext(ctx).
		Model(&domain.FocusSession{}).
		Where("id = ? AND user_id = ?", session.ID, session.UserID).
		Updates(session).Error
}

// CountSessionsByUser is a cheap existence check used by GET /sync/has-data.
func (r *FocusRepository) CountSessionsByUser(ctx context.Context, userID string) (int64, error) {
	var count int64
	err := r.db.WithContext(ctx).Model(&domain.FocusSession{}).
		Where("user_id = ?", userID).Count(&count).Error
	return count, err
}

func (r *FocusRepository) ListAllSessions(ctx context.Context, userID string) ([]domain.FocusSession, error) {
	var sessions []domain.FocusSession
	err := r.db.WithContext(ctx).
		Where("user_id = ?", userID).
		Order("started_at DESC").
		Find(&sessions).Error
	if err != nil {
		return nil, err
	}
	return r.enrichWithTaskSyncIDs(ctx, sessions)
}

// enrichWithTaskSyncIDs looks up the sync_id for each session's task_id and
// populates the transient TaskSyncID field so clients can resolve task links
// by UUID instead of server integer ID.
func (r *FocusRepository) enrichWithTaskSyncIDs(ctx context.Context, sessions []domain.FocusSession) ([]domain.FocusSession, error) {
	// Collect unique task IDs
	taskIDs := make(map[int]struct{})
	for _, s := range sessions {
		if s.TaskID != nil {
			taskIDs[*s.TaskID] = struct{}{}
		}
	}
	if len(taskIDs) == 0 {
		return sessions, nil
	}

	ids := make([]int, 0, len(taskIDs))
	for id := range taskIDs {
		ids = append(ids, id)
	}

	// Batch-fetch task sync IDs
	type taskSyncRow struct {
		ID     int
		SyncID string
	}
	var rows []taskSyncRow
	err := r.db.WithContext(ctx).
		Table("tasks").
		Select("id, sync_id").
		Where("id IN ?", ids).
		Find(&rows).Error
	if err != nil {
		return nil, fmt.Errorf("fetch task sync IDs: %w", err)
	}

	syncMap := make(map[int]string, len(rows))
	for _, row := range rows {
		syncMap[row.ID] = row.SyncID
	}

	// Populate TaskSyncID on each session
	for i := range sessions {
		if sessions[i].TaskID != nil {
			if syncID, ok := syncMap[*sessions[i].TaskID]; ok {
				sessions[i].TaskSyncID = &syncID
			}
		}
	}
	return sessions, nil
}

func (r *FocusRepository) ListSessionsByUserPaginated(ctx context.Context, userID string, cursor *ports.PaginationCursor, limit int) ([]domain.FocusSession, error) {
	sessions := make([]domain.FocusSession, 0)
	query := r.db.WithContext(ctx).
		Where("user_id = ?", userID)

	if cursor != nil {
		query = query.Where(
			"(updated_at > ? OR (updated_at = ? AND id > ?))",
			cursor.UpdatedAt, cursor.UpdatedAt, cursor.ID,
		)
	}

	err := query.
		Order("updated_at ASC, id ASC").
		Limit(limit).
		Find(&sessions).Error
	if err != nil {
		return nil, fmt.Errorf("list sessions paginated: %w", err)
	}
	return r.enrichWithTaskSyncIDs(ctx, sessions)
}

func (r *FocusRepository) GetStatsByDate(ctx context.Context, userID string, date time.Time) (*domain.FocusStats, error) {
	var stats domain.FocusStats
	err := r.db.WithContext(ctx).
		Where("user_id = ? AND date = ?", userID, date.Format("2006-01-02")).
		First(&stats).Error
	if errors.Is(err, gorm.ErrRecordNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &stats, nil
}

func (r *FocusRepository) GetTaskStats(ctx context.Context, userID string, taskID int) (*domain.TaskFocusStats, error) {
	var result domain.TaskFocusStats
	err := r.db.WithContext(ctx).Raw(`
		SELECT
			? AS task_id,
			COUNT(*) AS total_sessions,
			COUNT(*) FILTER (WHERE was_completed = true) AS completed_count,
			COALESCE(SUM(elapsed_seconds), 0) AS total_focus_seconds,
			COALESCE(SUM(total_pause_seconds), 0) AS total_pause_seconds,
			CASE WHEN COUNT(*) > 0 THEN COALESCE(SUM(elapsed_seconds), 0) / COUNT(*) ELSE 0 END AS average_focus
		FROM focus_sessions
		WHERE user_id = ? AND task_id = ?
	`, taskID, userID, taskID).Scan(&result).Error
	if err != nil {
		return nil, err
	}
	return &result, nil
}

// sessionUpsertConflict builds the ON CONFLICT clause for session batches.
// D3: last-write-wins + monotonic ended_at. The old unconditional DO UPDATE
// let a stale device resurrect a closed session (its copy still had
// ended_at=NULL) and silently drop newer server edits (journal, ratings).
// Now: a row is replaced only by a strictly newer one, and ended_at can only
// transition NULL→set, never back (the domain has no reopen; a NULL incoming
// ended_at over a closed row is always a stale copy, not a reopen).
//
// What clients leave out never erases what is stored: no client says that a
// session was unlinked from its task, and Windows sends its edits without the
// task or the pauses. So the link stays and the counters only grow.
//
// A tie only fills in a task, a note or a rating. iOS sends startedAt as
// updatedAt, so what the user writes after the first sync arrives with the same
// timestamp. Web and iOS also send back copies that they pulled, incomplete and
// with the same timestamp. Limit: an old note that is not empty replaces a newer
// one on a tie.
//
// The user_id condition keeps the row of another user untouched even if it
// appears between the ID check in UpsertSessionBatch and this insert.
func sessionUpsertConflict() clause.OnConflict {
	assignments := map[string]any{
		"ended_at":            newerWins("ended_at", "COALESCE(EXCLUDED.ended_at, focus_sessions.ended_at)", "FALSE"),
		"journal_note":        newerWins("journal_note", "EXCLUDED.journal_note", "EXCLUDED.journal_note <> ''"),
		"task_id":             newerWins("task_id", "COALESCE(EXCLUDED.task_id, focus_sessions.task_id)", "focus_sessions.task_id IS NULL"),
		"satisfaction_rating": newerWins("satisfaction_rating", "EXCLUDED.satisfaction_rating", "EXCLUDED.satisfaction_rating > 0"),
	}
	for _, column := range []string{
		"duration_seconds", "elapsed_seconds", "mode", "phase", "was_completed", "updated_at",
	} {
		assignments[column] = newerWins(column, "EXCLUDED."+column, "FALSE")
	}
	for _, column := range []string{"pause_count", "total_pause_seconds", "interruptions", "pomodoro_number"} {
		assignments[column] = newerWins(column, "GREATEST(EXCLUDED."+column+", focus_sessions."+column+")", "FALSE")
	}
	return clause.OnConflict{
		Columns:   []clause.Column{{Name: "id"}},
		DoUpdates: clause.Assignments(assignments),
		Where: clause.Where{Exprs: []clause.Expression{
			gorm.Expr("EXCLUDED.updated_at >= focus_sessions.updated_at"),
			gorm.Expr("focus_sessions.user_id = EXCLUDED.user_id"),
		}},
	}
}

// newerWins takes the incoming value when its row is newer, or when both have
// the same timestamp and onTie holds. The arguments are constants of this file.
func newerWins(column, incoming, onTie string) clause.Expr {
	return gorm.Expr("CASE WHEN EXCLUDED.updated_at > focus_sessions.updated_at OR (" + onTie + ") THEN " +
		incoming + " ELSE focus_sessions." + column + " END")
}

// UpsertSessionBatch stores a batch that belongs to one user: callers
// (sync_service.SyncSessions / InitialUpload) stamp every session with the
// authenticated user's ID. Sending the same batch again changes nothing.
func (r *FocusRepository) UpsertSessionBatch(ctx context.Context, sessions []domain.FocusSession) error {
	if len(sessions) == 0 {
		return nil
	}
	userID := sessions[0].UserID
	ids := make([]string, 0, len(sessions))
	lowerIDs := make([]string, 0, len(sessions))
	starts := make([]time.Time, 0, len(sessions))
	for _, session := range sessions {
		ids = append(ids, session.ID)
		lowerIDs = append(lowerIDs, strings.ToLower(session.ID))
		starts = append(starts, session.StartedAt)
	}

	return r.db.WithContext(ctx).Transaction(func(tx *gorm.DB) error {
		var owned []domain.FocusSession
		if err := tx.
			Select("id", "started_at", "mode", "phase", "elapsed_seconds").
			Where("user_id = ? AND (LOWER(id) IN ? OR started_at IN ?)", userID, lowerIDs, starts).
			Order("updated_at DESC, id").
			Find(&owned).Error; err != nil {
			return fmt.Errorf("upsert session batch own rows: %w", err)
		}

		var foreignIDs []string
		if err := tx.
			Model(&domain.FocusSession{}).
			Where("id IN ? AND user_id <> ?", ids, userID).
			Pluck("id", &foreignIDs).Error; err != nil {
			return fmt.Errorf("upsert session batch idor pre-check: %w", err)
		}

		resolved := resolveSessionIDs(sessions, owned, foreignIDs)
		if err := linkTasksBySyncID(tx, userID, resolved); err != nil {
			return err
		}
		return tx.Clauses(sessionUpsertConflict()).Create(&resolved).Error
	})
}

// resolveSessionIDs returns the batch with the ID under which each session is
// stored, and at most one session per ID (ON CONFLICT cannot touch a row twice).
//
//  1. A session the user already has keeps its stored ID. The comparison ignores
//     case: iOS writes UUIDs in upper case and Windows in lower case.
//  2. The server used to give every new session an ID of its own, so clients may
//     know a stored session under another one. It is recognized by its start,
//     mode, phase and elapsed time.
//  3. An ID that belongs to ANOTHER user is replaced, so nobody can overwrite a
//     row by sending its ID. The replacement depends only on the user and the ID:
//     sending the session again finds the same row.
//  4. Any other ID is new and stays as the client sent it. This lets a caller
//     tell from (3) that an ID exists, but only one that they already know.
func resolveSessionIDs(sessions, owned []domain.FocusSession, foreignIDs []string) []domain.FocusSession {
	storedByID := make(map[string]string, len(owned))
	storedByContent := make(map[sessionContent]string, len(owned))
	for _, row := range owned {
		storedByID[strings.ToLower(row.ID)] = row.ID
		if _, ok := storedByContent[contentOf(row)]; !ok {
			storedByContent[contentOf(row)] = row.ID
		}
	}
	foreign := make(map[string]struct{}, len(foreignIDs))
	for _, id := range foreignIDs {
		foreign[id] = struct{}{}
	}

	out := make([]domain.FocusSession, 0, len(sessions))
	position := make(map[string]int, len(sessions))
	for _, session := range sessions {
		if session.ID == "" {
			// The column has no default: empty IDs would all share one row.
			session.ID = uuid.NewString()
		} else if id, ok := storedByID[strings.ToLower(session.ID)]; ok {
			session.ID = id
		} else if id, ok := storedByContent[contentOf(session)]; ok {
			session.ID = id
		} else if _, ok := foreign[session.ID]; ok {
			slog.Warn("UpsertSessionBatch: session ID belongs to another user; storing it under a derived ID",
				"sessionId", session.ID, "userId", session.UserID)
			session.ID = uuid.NewSHA1(uuid.NameSpaceOID, []byte(session.UserID+"/"+session.ID)).String()
		}

		at, repeated := position[session.ID]
		if !repeated {
			position[session.ID] = len(out)
			out = append(out, session)
			continue
		}
		out[at] = combineCopies(out[at], session)
	}
	// Two devices that send the same sessions lock the rows in the same order.
	sort.Slice(out, func(i, j int) bool { return out[i].ID < out[j].ID })
	return out
}

// combineCopies joins two copies of a session with the rules of
// sessionUpsertConflict.
func combineCopies(kept, other domain.FocusSession) domain.FocusSession {
	if other.UpdatedAt.After(kept.UpdatedAt) {
		kept, other = other, kept
	}
	if kept.TaskID == nil && kept.TaskSyncID == nil {
		kept.TaskID, kept.TaskSyncID = other.TaskID, other.TaskSyncID
	}
	if kept.UpdatedAt.Equal(other.UpdatedAt) {
		if kept.JournalNote == "" {
			kept.JournalNote = other.JournalNote
		}
		if kept.SatisfactionRating == 0 {
			kept.SatisfactionRating = other.SatisfactionRating
		}
	}
	return kept
}

// linkTasksBySyncID sets the task of the sessions that name it by syncId, as web
// does. Only tasks of the same user count.
func linkTasksBySyncID(tx *gorm.DB, userID string, sessions []domain.FocusSession) error {
	var syncIDs []string
	for _, session := range sessions {
		if session.TaskID == nil && session.TaskSyncID != nil && *session.TaskSyncID != "" {
			syncIDs = append(syncIDs, *session.TaskSyncID)
		}
	}
	if len(syncIDs) == 0 {
		return nil
	}
	var tasks []domain.Task
	if err := tx.Select("id", "sync_id").Where("user_id = ? AND sync_id IN ?", userID, syncIDs).Find(&tasks).Error; err != nil {
		return fmt.Errorf("resolve session tasks: %w", err)
	}
	idBySyncID := make(map[string]int, len(tasks))
	for _, task := range tasks {
		idBySyncID[task.SyncID] = task.ID
	}
	for i := range sessions {
		if sessions[i].TaskID != nil || sessions[i].TaskSyncID == nil {
			continue
		}
		if id, ok := idBySyncID[*sessions[i].TaskSyncID]; ok {
			sessions[i].TaskID = &id
		}
	}
	return nil
}

// sessionContent identifies a session without its ID.
type sessionContent struct {
	startedAt int64
	mode      string
	phase     string
	elapsed   int
}

func contentOf(s domain.FocusSession) sessionContent {
	// Postgres keeps microseconds.
	return sessionContent{s.StartedAt.UnixMicro(), s.Mode, s.Phase, s.ElapsedSeconds}
}

func (r *FocusRepository) ListSessionsUpdatedSince(ctx context.Context, userID string, since time.Time) ([]domain.FocusSession, error) {
	var sessions []domain.FocusSession
	err := r.db.WithContext(ctx).
		Where("user_id = ? AND updated_at > ?", userID, since).
		Order("updated_at ASC").
		Find(&sessions).Error
	if err != nil {
		return nil, err
	}
	return r.enrichWithTaskSyncIDs(ctx, sessions)
}

func (r *FocusRepository) RecomputeStatsForDates(ctx context.Context, userID string, dates []time.Time) error {
	if len(dates) == 0 {
		return nil
	}

	return r.db.WithContext(ctx).Transaction(func(tx *gorm.DB) error {
		// D4: serialize concurrent recomputes for this user. Without this,
		// two overlapping SyncSessions interleave aggregate-read +
		// stats-write and the stale computation wins (silent undercount
		// until that date is recomputed again). The lock is scoped to the
		// transaction (released on commit/rollback).
		if err := tx.Exec("SELECT pg_advisory_xact_lock(hashtext(?))", "stats:"+userID).Error; err != nil {
			return err
		}
		for _, date := range dates {
			dateStr := date.Format("2006-01-02")

			var result struct {
				Count                 int
				Pomodoros             int
				PomodoroDuration      int
				Breaks                int
				BreakDuration         int
				Rests                 int
				RestDuration          int
				FlowtimeSeconds       int
				TimeblockSeconds      int
				StopwatchSeconds      int
				FlowtimeCount         int
				TimeblockCount        int
				StopwatchCount        int
				LongestSessionSeconds int
			}

			err := tx.Raw(`
				SELECT
					COUNT(*) AS count,
					COUNT(*) FILTER (WHERE mode = 'pomodoro' AND phase = 'work') AS pomodoros,
					COALESCE(SUM(elapsed_seconds) FILTER (WHERE mode = 'pomodoro' AND phase = 'work'), 0) AS pomodoro_duration,
					COUNT(*) FILTER (WHERE mode = 'pomodoro' AND phase IN ('short_break', 'break')) AS breaks,
					COALESCE(SUM(elapsed_seconds) FILTER (WHERE mode = 'pomodoro' AND phase IN ('short_break', 'break')), 0) AS break_duration,
					COUNT(*) FILTER (WHERE mode = 'pomodoro' AND phase = 'long_break') AS rests,
					COALESCE(SUM(elapsed_seconds) FILTER (WHERE mode = 'pomodoro' AND phase = 'long_break'), 0) AS rest_duration,
					COALESCE(SUM(elapsed_seconds) FILTER (WHERE mode = 'flowtime'), 0) AS flowtime_seconds,
					COALESCE(SUM(elapsed_seconds) FILTER (WHERE mode = 'timeblock'), 0) AS timeblock_seconds,
					COALESCE(SUM(elapsed_seconds) FILTER (WHERE mode = 'stopwatch'), 0) AS stopwatch_seconds,
					COUNT(*) FILTER (WHERE mode = 'flowtime') AS flowtime_count,
					COUNT(*) FILTER (WHERE mode = 'timeblock') AS timeblock_count,
					COUNT(*) FILTER (WHERE mode = 'stopwatch') AS stopwatch_count,
					COALESCE(MAX(elapsed_seconds), 0) AS longest_session_seconds
				FROM focus_sessions
				-- D5: canonical UTC day bucket, matching collectAffectedDates.
				WHERE user_id = ? AND (started_at AT TIME ZONE 'UTC')::date = ?
			`, userID, dateStr).Scan(&result).Error
			if err != nil {
				return err
			}

			// Find existing stats row for this date or create new
			var existing domain.FocusStats
			err = tx.Where("user_id = ? AND date = ?", userID, dateStr).First(&existing).Error
			if err != nil && !errors.Is(err, gorm.ErrRecordNotFound) {
				return err
			}

			stats := domain.FocusStats{
				UserID:                userID,
				Date:                  date,
				Count:                 result.Count,
				Pomodoros:             result.Pomodoros,
				PomodoroDuration:      result.PomodoroDuration,
				Breaks:                result.Breaks,
				BreakDuration:         result.BreakDuration,
				Rests:                 result.Rests,
				RestDuration:          result.RestDuration,
				FlowtimeSeconds:       result.FlowtimeSeconds,
				TimeblockSeconds:      result.TimeblockSeconds,
				StopwatchSeconds:      result.StopwatchSeconds,
				FlowtimeCount:         result.FlowtimeCount,
				TimeblockCount:        result.TimeblockCount,
				StopwatchCount:        result.StopwatchCount,
				LongestSessionSeconds: result.LongestSessionSeconds,
			}

			if existing.ID != 0 {
				stats.ID = existing.ID
				stats.DailyGoal = existing.DailyGoal
				stats.DailyCompleted = existing.DailyCompleted
				stats.TasksCompleted = existing.TasksCompleted
			}

			if err := tx.Save(&stats).Error; err != nil {
				return err
			}
		}
		return nil
	})
}

// CloseStaleSessions closes focus sessions that have been left open longer than
// ttl (ended_at IS NULL AND started_at < now() - ttl), setting ended_at = now()
// and updated_at = now(). It does not touch was_completed — a session that was
// completed but never got its ended_at timestamp keeps was_completed=true, and a
// session abandoned by the client stays was_completed=false (now queryable as
// abandoned since ended_at is set). Returns one StaleSessionClosed per row so
// the caller can recompute the affected daily stats.
//
// Uses explicit SQL rather than gorm.Updates(struct) because the latter ignores
// zero-value fields and ended_at/updated_at are being set to non-zero values
// that must always be written.
func (r *FocusRepository) CloseStaleSessions(ctx context.Context, ttl time.Duration) ([]domain.StaleSessionClosed, error) {
	threshold := time.Now().Add(-ttl)

	rows, err := r.db.WithContext(ctx).Raw(`
		UPDATE focus_sessions
		SET ended_at = now(),
		    updated_at = now()
		WHERE ended_at IS NULL
		  AND started_at < ?
		RETURNING user_id, started_at
	`, threshold).Rows()
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var result []domain.StaleSessionClosed
	for rows.Next() {
		var c domain.StaleSessionClosed
		if err := rows.Scan(&c.UserID, &c.StartedAt); err != nil {
			return nil, err
		}
		result = append(result, c)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return result, nil
}

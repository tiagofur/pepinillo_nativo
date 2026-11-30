package postgres

import (
	"context"
	"database/sql"
	"encoding/json"
	"fmt"
	"os"
	"testing"
	"time"

	"gorm.io/driver/postgres"
	"gorm.io/gorm"

	"pepinillo/backend/internal/domain"
)

// Issue #1023 (S1/S2): the server must tell «the user removed the plan»
// (plannedDate: null) apart from «this client predates #991» (key absent). A
// stored plan survives a legacy upload and an upload that loses the LWW race,
// and is cleared only by an explicit null. Payloads are decoded the way the
// HTTP handler decodes them (json.Unmarshal into domain.Task). Runs only when
// TASK_TEST_DATABASE_URL points at a database with all migrations applied
// (scratch database; the test removes its own rows).
func TestTaskSyncPlannedDateAbsentVersusNull(t *testing.T) {
	dsn := os.Getenv("TASK_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("TASK_TEST_DATABASE_URL not set")
	}
	db, err := gorm.Open(postgres.Open(dsn), &gorm.Config{})
	if err != nil {
		t.Fatal(err)
	}

	userID := "00000000-0000-0000-0000-000000000a23"
	t.Cleanup(func() { db.Exec("DELETE FROM users WHERE id = ?", userID) })
	db.Exec("DELETE FROM users WHERE id = ?", userID)
	if err := db.Exec(
		`INSERT INTO users (id, email, name, created_at) VALUES (?, ?, ?, now())`,
		userID, "task-1023@x.test", "Task 1023",
	).Error; err != nil {
		t.Fatal(err)
	}

	repo := NewTaskRepository(db)
	// Past instants only: the server clamps future device stamps to "now", and a
	// clamped upload would lose the LWW comparison instead of exercising it.
	friday := time.Date(2026, 11, 20, 0, 0, 0, 0, time.UTC)
	nextFriday := time.Date(2026, 11, 27, 0, 0, 0, 0, time.UTC)
	storedAt := time.Date(2026, 11, 18, 9, 0, 0, 0, time.UTC)
	newer := time.Date(2026, 11, 18, 10, 0, 0, 0, time.UTC)
	older := time.Date(2026, 11, 18, 8, 0, 0, 0, time.UTC)

	seed := func(syncID string) {
		t.Cleanup(func() { db.Exec("DELETE FROM tasks WHERE sync_id = ?", syncID) })
		db.Exec("DELETE FROM tasks WHERE sync_id = ?", syncID)
		if err := db.Exec(
			`INSERT INTO tasks (sync_id, user_id, title, planned_date, tracking_mode, updated_at)
			 VALUES (?, ?, 'Planned', ?, 'pomodoro', ?)`,
			syncID, userID, friday, storedAt,
		).Error; err != nil {
			t.Fatal(err)
		}
	}
	decode := func(syncID, key string, at time.Time) domain.Task {
		payload := fmt.Sprintf(
			`{"syncId":%q,"title":"Upload","trackingMode":"pomodoro","updatedAt":%q%s}`,
			syncID, at.Format(time.RFC3339), key,
		)
		var task domain.Task
		if err := json.Unmarshal([]byte(payload), &task); err != nil {
			t.Fatalf("payload must decode: %v", err)
		}
		return task
	}
	storedPlan := func(syncID string) (sql.NullTime, error) {
		var planned sql.NullTime
		err := db.Raw(`SELECT planned_date FROM tasks WHERE sync_id = ?`, syncID).Scan(&planned).Error
		return planned, err
	}

	cases := []struct {
		name   string
		syncID string
		key    string
		at     time.Time
		want   *time.Time
	}{
		{"legacy upload without the key keeps the stored plan", "td1023-legacy", "", newer, &friday},
		{"explicit null clears the stored plan", "td1023-clear", `,"plannedDate":null`, newer, nil},
		{"a sent date replaces the stored plan", "td1023-assign", `,"plannedDate":"2026-11-27T00:00:00Z"`, newer, &nextFriday},
		{"an upload that loses the LWW race leaves the plan alone", "td1023-stale", "", older, &friday},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			seed(tc.syncID)
			if _, err := repo.Sync(context.Background(), userID, []domain.Task{decode(tc.syncID, tc.key, tc.at)}, nil, nil); err != nil {
				t.Fatal(err)
			}
			got, err := storedPlan(tc.syncID)
			if err != nil {
				t.Fatal(err)
			}
			switch {
			case tc.want == nil && got.Valid:
				t.Fatalf("planned_date = %v, want NULL", got.Time)
			case tc.want != nil && !got.Valid:
				t.Fatalf("planned_date = NULL, want %v", tc.want)
			case tc.want != nil && !got.Time.Equal(*tc.want):
				t.Fatalf("planned_date = %v, want %v", got.Time, tc.want)
			}
		})
	}

	// The single-task write entry point follows the same rule.
	t.Run("single-task upsert without the key keeps the stored plan", func(t *testing.T) {
		seed("td1023-upsert")
		task := decode("td1023-upsert", "", newer)
		task.UserID = userID
		if err := repo.Upsert(context.Background(), &task); err != nil {
			t.Fatal(err)
		}
		got, err := storedPlan("td1023-upsert")
		if err != nil {
			t.Fatal(err)
		}
		if !got.Valid || !got.Time.Equal(friday) {
			t.Fatalf("planned_date = %v, want %v", got.Time, friday)
		}
	})
}

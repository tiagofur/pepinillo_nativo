package postgres

import (
	"context"
	"os"
	"testing"
	"time"

	"gorm.io/driver/postgres"
	"gorm.io/gorm"

	"pepinillo/backend/internal/domain"
)

const (
	upperID  = "A1B2C3D4-0000-4000-8000-0000000000AA"
	lowerID  = "a1b2c3d4-0000-4000-8000-0000000000aa"
	legacyID = "b1b2c3d4-0000-4000-8000-0000000000bb"
)

var sessionStart = time.Date(2026, 8, 4, 10, 0, 0, 123456000, time.UTC)

func workSession(userID, id string) domain.FocusSession {
	ended := sessionStart.Add(25 * time.Minute)
	return domain.FocusSession{
		ID: id, UserID: userID, Mode: "pomodoro", Phase: "work",
		StartedAt: sessionStart, EndedAt: &ended,
		DurationSeconds: 1500, ElapsedSeconds: 1500, WasCompleted: true,
		CreatedAt: sessionStart, UpdatedAt: sessionStart,
	}
}

func TestResolveSessionIDs(t *testing.T) {
	const user = "u1"
	other := workSession(user, legacyID)
	other.ElapsedSeconds = 60

	cases := []struct {
		name    string
		owned   []domain.FocusSession
		foreign []string
		want    string // Empty: any ID except the one sent.
	}{
		{"a new session keeps its ID", nil, nil, upperID},
		{"a stored ID matches in any case", []domain.FocusSession{workSession(user, lowerID)}, nil, lowerID},
		{"a session stored under another ID is found", []domain.FocusSession{workSession(user, legacyID)}, nil, legacyID},
		{"its own ID wins over an old copy", []domain.FocusSession{workSession(user, legacyID), workSession(user, upperID)}, nil, upperID},
		{"another session with the same start stays apart", []domain.FocusSession{other}, nil, upperID},
		{"the ID of another user is replaced", nil, []string{upperID}, ""},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			batch := []domain.FocusSession{workSession(user, upperID)}
			got := resolveSessionIDs(batch, tc.owned, tc.foreign)
			if len(got) != 1 || batch[0].ID != upperID {
				t.Fatalf("got %d sessions, input ID %q", len(got), batch[0].ID)
			}
			if tc.want != "" && got[0].ID != tc.want {
				t.Fatalf("ID = %q, want %q", got[0].ID, tc.want)
			}
			if tc.want == "" {
				again := resolveSessionIDs(batch, tc.owned, tc.foreign)
				if got[0].ID == upperID || got[0].ID != again[0].ID {
					t.Fatalf("replacement must be new and stable: %q, then %q", got[0].ID, again[0].ID)
				}
				if theirs := resolveSessionIDs([]domain.FocusSession{workSession("u2", upperID)}, nil, tc.foreign); theirs[0].ID == got[0].ID {
					t.Fatal("two users share a replacement ID")
				}
			}
		})
	}
}

func TestResolveSessionIDsOncePerRow(t *testing.T) {
	withNote := workSession("u1", legacyID)
	withNote.JournalNote = "note"
	rated := workSession("u1", upperID)
	rated.SatisfactionRating = 4
	newer := workSession("u1", upperID)
	newer.UpdatedAt = newer.UpdatedAt.Add(time.Hour)
	owned := []domain.FocusSession{workSession("u1", legacyID)}

	got := resolveSessionIDs([]domain.FocusSession{rated, withNote, workSession("u1", upperID)}, owned, nil)
	if len(got) != 1 || got[0].JournalNote != "note" || got[0].SatisfactionRating != 4 {
		t.Fatalf("a tie must keep the note and the rating: %+v", got)
	}
	got = resolveSessionIDs([]domain.FocusSession{withNote, newer}, owned, nil)
	if len(got) != 1 || !got[0].UpdatedAt.Equal(newer.UpdatedAt) || got[0].ID != legacyID {
		t.Fatalf("the newer copy must win under the stored ID: %+v", got)
	}

	empty := workSession("u1", "")
	got = resolveSessionIDs([]domain.FocusSession{empty, empty}, nil, nil)
	if len(got) != 2 || got[0].ID == "" || got[0].ID == got[1].ID {
		t.Fatalf("sessions without ID need one each: %+v", got)
	}
}

// Runs only when TASK_TEST_DATABASE_URL points at a scratch database with all
// migrations applied; it cleans its own rows.
func TestUpsertSessionBatchDoesNotDuplicate(t *testing.T) {
	dsn := os.Getenv("TASK_TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("TASK_TEST_DATABASE_URL not set")
	}
	db, err := gorm.Open(postgres.Open(dsn), &gorm.Config{})
	if err != nil {
		t.Fatal(err)
	}
	ctx := context.Background()
	repo := NewFocusRepository(db)
	const me, victim = "00000000-0000-0000-0000-0000000005e1", "00000000-0000-0000-0000-0000000005e2"
	clean := func() { db.Exec("DELETE FROM users WHERE id IN (?, ?)", me, victim) }
	clean()
	t.Cleanup(clean)
	for id, email := range map[string]string{me: "sessions-me@x.test", victim: "sessions-victim@x.test"} {
		if err := db.Exec(`INSERT INTO users (id, email, name, created_at) VALUES (?, ?, 'Sessions', now())`, id, email).Error; err != nil {
			t.Fatal(err)
		}
	}
	push := func(sessions ...domain.FocusSession) {
		t.Helper()
		if err := repo.UpsertSessionBatch(ctx, sessions); err != nil {
			t.Fatal(err)
		}
	}
	only := func(userID string) domain.FocusSession {
		t.Helper()
		rows, err := repo.ListAllSessions(ctx, userID)
		if err != nil {
			t.Fatal(err)
		}
		if len(rows) != 1 {
			t.Fatalf("%d rows, want 1", len(rows))
		}
		return rows[0]
	}

	// iOS sends a session, sends it again and then writes the journal, always
	// with updatedAt = startedAt.
	first := workSession(me, upperID)
	first.PauseCount = 2
	push(first)
	push(first)
	noted := first
	noted.JournalNote, noted.SatisfactionRating = "from iOS", 4
	push(noted)
	if row := only(me); row.ID != upperID || row.JournalNote != "from iOS" || row.TaskID != nil {
		t.Fatalf("stored %q with note %q", row.ID, row.JournalNote)
	}

	// The task reaches the server after the session. Web names it by syncId; a
	// task of another user does not count.
	title, taskSyncID, strangeSyncID := "Mine", "sync-session-mine", "sync-session-victim"
	mine := domain.Task{SyncID: taskSyncID, UserID: me, Title: &title, TrackingMode: "pomodoro", UpdatedAt: sessionStart}
	theirs := domain.Task{SyncID: strangeSyncID, UserID: victim, Title: &title, TrackingMode: "pomodoro", UpdatedAt: sessionStart}
	for _, task := range []*domain.Task{&mine, &theirs} {
		if err := db.Create(task).Error; err != nil {
			t.Fatal(err)
		}
	}
	linked := first
	linked.TaskSyncID = &strangeSyncID
	push(linked)
	if row := only(me); row.TaskID != nil {
		t.Fatalf("linked to a task of another user: %d", *row.TaskID)
	}
	linked.TaskSyncID = &taskSyncID
	push(linked)
	if row := only(me); row.TaskID == nil || *row.TaskID != mine.ID {
		t.Fatalf("task = %v, want %d", row.TaskID, mine.ID)
	}

	// Another device sends back the copy that it pulled, incomplete and with the
	// same timestamp: web on every change, iOS when it signs in again.
	echo := workSession(me, upperID)
	echo.Mode, echo.Phase = "flowtime", "flow"
	echo.EndedAt = nil
	echo.ElapsedSeconds = 1
	push(echo)
	if row := only(me); row.JournalNote != "from iOS" || row.SatisfactionRating != 4 || row.PauseCount != 2 ||
		row.Mode != "pomodoro" || row.Phase != "work" || row.TaskID == nil || row.ElapsedSeconds != 1500 || row.EndedAt == nil {
		t.Fatalf("an incomplete copy changed the row: %+v", row)
	}

	// Windows edits the same session with the ID in lower case. The late copy
	// from iOS is older and must not undo it.
	edited := workSession(me, lowerID)
	edited.JournalNote = "from Windows"
	edited.UpdatedAt = sessionStart.Add(time.Hour)
	push(edited)
	push(noted)
	if row := only(me); row.ID != upperID || row.JournalNote != "from Windows" || row.TaskID == nil || row.PauseCount != 2 {
		t.Fatalf("stored %q with note %q", row.ID, row.JournalNote)
	}

	// A row that the server stored under an ID of its own before this fix.
	if err := db.Exec("UPDATE focus_sessions SET id = ? WHERE id = ?", legacyID, upperID).Error; err != nil {
		t.Fatal(err)
	}
	push(workSession(me, upperID), workSession(me, legacyID))
	if row := only(me); row.ID != legacyID {
		t.Fatalf("stored %q, want %q", row.ID, legacyID)
	}

	// Another user sends that ID, twice: their row is separate and mine intact.
	theft := workSession(victim, legacyID)
	theft.JournalNote = "stolen"
	theft.UpdatedAt = sessionStart.Add(48 * time.Hour)
	push(theft)
	push(theft)
	if row := only(me); row.JournalNote != "from Windows" {
		t.Fatalf("another user changed the note to %q", row.JournalNote)
	}
	if row := only(victim); row.ID == legacyID || row.JournalNote != "stolen" {
		t.Fatalf("stored %q with note %q", row.ID, row.JournalNote)
	}

	// The insert itself refuses a row of another user, without the ID check.
	race := []domain.FocusSession{theft}
	if err := db.Clauses(sessionUpsertConflict()).Create(&race).Error; err != nil {
		t.Fatal(err)
	}
	if row := only(me); row.JournalNote != "from Windows" {
		t.Fatalf("the insert overwrote another user: %q", row.JournalNote)
	}
}

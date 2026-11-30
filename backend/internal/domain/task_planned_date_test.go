package domain

import (
	"encoding/json"
	"os"
	"testing"
	"time"
)

// Issue #1023 (S4): the backend leg of the shared «Quitar fecha» case table.
// The upload cases pin both halves of the rule: decoding tells an absent key
// apart from an explicit null, and PlannedDateToStore never lets an absent key
// erase a stored plan while a sent key (null included) always wins.
func TestPlannedDateClearFixture(t *testing.T) {
	raw, err := os.ReadFile("../../../contracts/fixtures/planned-date-clear-cases-1023.json")
	if err != nil {
		t.Fatalf("fixture must exist in the repo: %v", err)
	}
	var fixture struct {
		Cases []struct {
			Name     string          `json:"name"`
			Kind     string          `json:"kind"`
			Wire     json.RawMessage `json:"wire"`
			Stored   *string         `json:"stored"`
			Expected *string         `json:"expected"`
		} `json:"cases"`
	}
	if err := json.Unmarshal(raw, &fixture); err != nil {
		t.Fatalf("fixture must decode: %v", err)
	}
	if len(fixture.Cases) == 0 {
		t.Fatal("fixture must carry cases")
	}

	day := func(iso string) time.Time {
		parsed, err := time.Parse("2006-01-02", iso)
		if err != nil {
			t.Fatalf("fixture day %q must be an ISO date: %v", iso, err)
		}
		return parsed
	}
	uploads := 0
	for _, tc := range fixture.Cases {
		if tc.Kind != "upload" {
			continue
		}
		uploads++
		t.Run(tc.Name, func(t *testing.T) {
			payload := `{"syncId":"fixture-1023","updatedAt":"2026-11-18T10:00:00Z"`
			wire := string(tc.Wire)
			wantProvided := wire != `"absent"`
			if wantProvided && wire != "null" {
				// The fixture speaks calendar days; the wire carries an instant.
				var iso string
				if err := json.Unmarshal(tc.Wire, &iso); err != nil {
					t.Fatalf("wire %s must be null, a date or \"absent\"", tc.Wire)
				}
				wire = `"` + day(iso).Format(time.RFC3339) + `"`
			}
			if wantProvided {
				payload += `,"plannedDate":` + wire
			}
			payload += `}`

			var incoming Task
			if err := json.Unmarshal([]byte(payload), &incoming); err != nil {
				t.Fatalf("payload must decode: %v", err)
			}
			if incoming.PlannedDateProvided != wantProvided {
				t.Fatalf("PlannedDateProvided = %v for wire %s, want %v", incoming.PlannedDateProvided, tc.Wire, wantProvided)
			}

			stored := Task{SyncID: "fixture-1023"}
			if tc.Stored != nil {
				d := day(*tc.Stored)
				stored.PlannedDate = &d
			}
			got := PlannedDateToStore(incoming, stored)
			switch {
			case tc.Expected == nil && got != nil:
				t.Fatalf("stored plan = %v, want none", got)
			case tc.Expected != nil && (got == nil || got.Format("2006-01-02") != *tc.Expected):
				t.Fatalf("stored plan = %v, want %s", got, *tc.Expected)
			}
		})
	}
	if uploads == 0 {
		t.Fatal("fixture must carry upload cases")
	}
}

package noop

import (
	"context"
	"log/slog"

	"pepinillo/backend/internal/ports"
)

type Storage struct{}

func NewStorage() *Storage {
	return &Storage{}
}

// UploadProfileImage always fails: an empty URL would look like a saved photo.
func (s *Storage) UploadProfileImage(context.Context, string, string, string, []byte) (string, error) {
	return "", ports.ErrImageStorageUnavailable
}

// Ping is a no-op for the noop backend (R1: keeps the FileStorage contract).
func (s *Storage) Ping(_ context.Context) error {
	return nil
}

// DeleteProfileImage is a no-op: this backend never stores images.
func (s *Storage) DeleteProfileImage(_ context.Context, _, _ string) error {
	return nil
}

// DeleteProfileImages is a no-op: this backend never stores images.
func (s *Storage) DeleteProfileImages(_ context.Context, _ string) error {
	return nil
}

// UnavailableStorage stands in when object storage is configured but could not
// be reached at boot. Account deletion must keep working, but images uploaded
// earlier may still exist, so each skipped deletion is reported for cleanup.
type UnavailableStorage struct {
	Storage
}

func NewUnavailableStorage() *UnavailableStorage {
	return &UnavailableStorage{}
}

func (s *UnavailableStorage) DeleteProfileImages(_ context.Context, userID string) error {
	slog.Error("object storage unavailable: profile images not deleted, manual cleanup needed", "userID", userID)
	return nil
}

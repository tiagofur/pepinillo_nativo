package services

import (
	"context"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/mock"

	"pepinillo/backend/internal/ports"
)

type fakeFileStorage struct {
	ports.FileStorage
	deletedFor []string
	err        error
}

func (f *fakeFileStorage) DeleteProfileImages(_ context.Context, userID string) error {
	f.deletedFor = append(f.deletedFor, userID)
	return f.err
}

func TestAuthService_DeleteAccount_DeletesProfileImages(t *testing.T) {
	users, store, logger := new(MockUserRepository), new(MockAuthStore), new(MockBehaviorLogger)
	logger.On("LogEvent", mock.Anything, "u1", "account_deleted", mock.Anything).Return(nil)
	store.On("RevokeAllRefreshTokens", mock.Anything, "u1").Return(nil)
	users.On("Delete", mock.Anything, "u1").Return(nil)
	storage := &fakeFileStorage{}
	service := createAuthService(users, store, new(MockNotifier), logger)
	service.SetFileStorage(storage)

	assert.NoError(t, service.DeleteAccount(context.Background(), "u1", nil))
	assert.Equal(t, []string{"u1"}, storage.deletedFor)
	users.AssertExpectations(t)
}

// The mocks have no expectations: touching the account or its tokens panics.
func TestAuthService_DeleteAccount_StorageFailureKeepsAccount(t *testing.T) {
	service := createAuthService(new(MockUserRepository), new(MockAuthStore), new(MockNotifier), new(MockBehaviorLogger))
	service.SetFileStorage(&fakeFileStorage{err: assert.AnError})

	assert.ErrorIs(t, service.DeleteAccount(context.Background(), "u1", nil), assert.AnError)
}

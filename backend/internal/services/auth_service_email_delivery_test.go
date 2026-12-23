package services

import (
	"context"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/mock"
)

func TestAuthService_ForgotPassword_ReportsDeliveryFailure(t *testing.T) {
	users, store, notifier := new(MockUserRepository), new(MockAuthStore), new(MockNotifier)
	user := createTestUser()
	users.On("GetByEmail", mock.Anything, user.Email).Return(user, nil)
	store.On("StorePasswordResetCode", mock.Anything, user.Email, mock.Anything, mock.Anything).Return(nil)
	notifier.On("SendPasswordResetCode", mock.Anything, user.Email, mock.Anything).Return(assert.AnError)
	service := createAuthService(users, store, notifier, new(MockBehaviorLogger))

	assert.ErrorIs(t, service.ForgotPassword(context.Background(), user.Email), ErrEmailDeliveryFailed)
}

func TestAuthService_RequestEmailChange_DeliveryFailureClearsPendingEmail(t *testing.T) {
	users, store, notifier := new(MockUserRepository), new(MockAuthStore), new(MockNotifier)
	user := createTestUser()
	const next = "next@example.com"
	users.On("GetByID", mock.Anything, user.ID).Return(user, nil)
	users.On("GetByEmail", mock.Anything, next).Return(nil, nil)
	users.On("UpdateEmailPending", mock.Anything, user.ID, next).Return(nil)
	users.On("RollbackEmailChange", mock.Anything, user.ID).Return(nil)
	store.On("StoreEmailVerificationCode", mock.Anything, next, mock.Anything, mock.Anything).Return(nil)
	notifier.On("SendEmailChangeVerification", mock.Anything, user.Email, next, mock.Anything).Return(assert.AnError)
	service := createAuthService(users, store, notifier, new(MockBehaviorLogger))

	_, err := service.RequestEmailChange(context.Background(), user.ID, next)

	assert.ErrorIs(t, err, ErrEmailDeliveryFailed)
	users.AssertExpectations(t)
}

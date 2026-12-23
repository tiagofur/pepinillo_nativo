package notifier

import (
	"context"
	"errors"
)

var errNoEmailProvider = errors.New("no email provider configured")

// UnavailableNotifier fails every send. Production uses it when no email
// provider is configured, so codes are never written to the logs.
type UnavailableNotifier struct{}

func (UnavailableNotifier) SendPasswordResetCode(context.Context, string, string) error {
	return errNoEmailProvider
}

func (UnavailableNotifier) SendEmailVerificationCode(context.Context, string, string) error {
	return errNoEmailProvider
}

func (UnavailableNotifier) SendEmailChangeVerification(context.Context, string, string, string) error {
	return errNoEmailProvider
}

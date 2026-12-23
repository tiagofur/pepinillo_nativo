package notifier

import (
	"log/slog"

	"pepinillo/backend/internal/ports"
)

// Options selects the email notifier for the running environment.
type Options struct {
	Provider       string
	SendGridAPIKey string
	FromEmail      string
	FromName       string
	Production     bool
}

// Select returns SendGrid when it is configured. Otherwise production fails
// every send, and other environments log the codes for local testing.
// A failed SendGrid send is never retried through the logs (#618).
func Select(opts Options) ports.Notifier {
	if opts.Provider == "sendgrid" {
		if sendgrid := NewSendGridNotifier(opts.SendGridAPIKey, opts.FromEmail, opts.FromName); sendgrid != nil {
			return sendgrid
		}
	}
	if opts.Production {
		slog.Error("no email provider configured: verification and recovery codes cannot be sent", "provider", opts.Provider)
		return UnavailableNotifier{}
	}
	slog.Warn("no email provider configured: codes are written to the log (development only)")
	return NewLogNotifier()
}

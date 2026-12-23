package notifier

import (
	"bytes"
	"context"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"pepinillo/backend/internal/ports"
)

const (
	testCode  = "482913"
	testEmail = "ana@example.com"
	newEmail  = "ana.new@example.com"
)

func captureLogs(t *testing.T) *bytes.Buffer {
	t.Helper()
	var buf bytes.Buffer
	previous := slog.Default()
	slog.SetDefault(slog.New(slog.NewJSONHandler(&buf, nil)))
	t.Cleanup(func() { slog.SetDefault(previous) })
	return &buf
}

func sendAll(n ports.Notifier) []error {
	ctx := context.Background()
	return []error{
		n.SendPasswordResetCode(ctx, testEmail, testCode),
		n.SendEmailVerificationCode(ctx, testEmail, testCode),
		n.SendEmailChangeVerification(ctx, testEmail, newEmail, testCode),
	}
}

func assertNoSecrets(t *testing.T, logs string) {
	t.Helper()
	for _, secret := range []string{testCode, testEmail, newEmail} {
		assert.NotContains(t, logs, secret)
	}
}

func TestSelect_SendGridNeverLogsCodesOrEmails(t *testing.T) {
	for _, status := range []int{http.StatusAccepted, http.StatusUnauthorized, http.StatusInternalServerError} {
		t.Run(http.StatusText(status), func(t *testing.T) {
			server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
				w.WriteHeader(status)
			}))
			defer server.Close()
			logs := captureLogs(t)

			n := Select(Options{Provider: "sendgrid", SendGridAPIKey: "key", FromEmail: "noreply@test.com", Production: true})
			sendgrid, ok := n.(*SendGridNotifier)
			require.True(t, ok)
			sendgrid.client.BaseURL = server.URL

			for _, err := range sendAll(n) {
				assert.Equal(t, status != http.StatusAccepted, err != nil)
			}
			assertNoSecrets(t, logs.String())
		})
	}
}

func TestSelect_ProductionWithoutProviderFailsWithoutLogging(t *testing.T) {
	for _, opts := range []Options{
		{Provider: "log", Production: true},
		{Provider: "sendgrid", FromEmail: "noreply@test.com", Production: true},
	} {
		logs := captureLogs(t)
		for _, err := range sendAll(Select(opts)) {
			assert.Error(t, err)
		}
		assertNoSecrets(t, logs.String())
	}
}

func TestSelect_DevelopmentLogsCodes(t *testing.T) {
	logs := captureLogs(t)
	for _, err := range sendAll(Select(Options{Provider: "log"})) {
		assert.NoError(t, err)
	}
	assert.Contains(t, logs.String(), testCode)
}

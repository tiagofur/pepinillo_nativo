package handlers

import (
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/gofiber/fiber/v2"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"pepinillo/backend/internal/adapters/behavior"
	"pepinillo/backend/internal/adapters/notifier"
	"pepinillo/backend/internal/adapters/stores/memory"
	"pepinillo/backend/internal/domain"
	"pepinillo/backend/internal/services"
)

func TestEmailDeliveryFailure_Returns503(t *testing.T) {
	users := newFakeUserRepository()
	_ = users.Create(t.Context(), &domain.User{ID: "u1", Email: "a@example.com"})
	auth := services.NewAuthService(users, memory.NewAuthStore(), notifier.UnavailableNotifier{}, behavior.NewNoopLogger(), nil, "secret", "issuer", 900, 3600)
	handler := NewAuthHandler(auth)
	app := fiber.New(fiber.Config{ErrorHandler: ErrorHandler})
	app.Post("/forgot", handler.ForgotPassword)
	app.Post("/resend", handler.ResendVerification)
	app.Post("/change", func(c *fiber.Ctx) error {
		c.Locals("userID", "u1")
		return handler.RequestEmailChange(c)
	})

	for path, body := range map[string]string{
		"/forgot": `{"email":"a@example.com"}`,
		"/resend": `{"email":"a@example.com"}`,
		"/change": `{"newEmail":"b@example.com"}`,
	} {
		req := httptest.NewRequest(http.MethodPost, path, strings.NewReader(body))
		req.Header.Set("Content-Type", "application/json")
		resp, err := app.Test(req)
		require.NoError(t, err)
		payload, _ := io.ReadAll(resp.Body)
		assert.Equal(t, http.StatusServiceUnavailable, resp.StatusCode, path)
		assert.JSONEq(t, `{"error":"email_delivery_failed"}`, string(payload), path)
	}
}

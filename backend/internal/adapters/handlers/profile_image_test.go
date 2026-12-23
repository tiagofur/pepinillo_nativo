package handlers

import (
	"bytes"
	"context"
	"mime/multipart"
	"net/http"
	"net/http/httptest"
	"testing"

	"github.com/gofiber/fiber/v2"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"

	"pepinillo/backend/internal/adapters/storage/noop"
	"pepinillo/backend/internal/domain"
	"pepinillo/backend/internal/ports"
)

type fakePhotoStorage struct {
	ports.FileStorage
	newURL    string
	deleted   []string
	deleteErr error
}

func (f *fakePhotoStorage) UploadProfileImage(context.Context, string, string, string, []byte) (string, error) {
	return f.newURL, nil
}

func (f *fakePhotoStorage) DeleteProfileImage(_ context.Context, _, url string) error {
	f.deleted = append(f.deleted, url)
	return f.deleteErr
}

func uploadPhoto(t *testing.T, users *fakeUserRepository, storage ports.FileStorage) int {
	t.Helper()
	app := fiber.New()
	app.Post("/image", func(c *fiber.Ctx) error {
		c.Locals("userID", "u1")
		return NewUserHandler(users, storage).UploadImage(c)
	})
	var body bytes.Buffer
	form := multipart.NewWriter(&body)
	part, err := form.CreateFormFile("image", "a.png")
	require.NoError(t, err)
	_, _ = part.Write([]byte("\x89PNG\r\n\x1a\n0000"))
	require.NoError(t, form.Close())
	req := httptest.NewRequest(http.MethodPost, "/image", &body)
	req.Header.Set("Content-Type", form.FormDataContentType())
	resp, err := app.Test(req)
	require.NoError(t, err)
	return resp.StatusCode
}

func TestUploadImage_DeletesPreviousPhoto(t *testing.T) {
	for name, deleteErr := range map[string]error{"deleted": nil, "cleanup fails": assert.AnError} {
		t.Run(name, func(t *testing.T) {
			users := newFakeUserRepository()
			previous := "https://cdn.test/old.png"
			_ = users.Create(t.Context(), &domain.User{ID: "u1", Email: "a@example.com", ImageURL: &previous})
			storage := &fakePhotoStorage{newURL: "https://cdn.test/new.png", deleteErr: deleteErr}

			assert.Equal(t, http.StatusOK, uploadPhoto(t, users, storage))
			assert.Equal(t, []string{"https://cdn.test/old.png"}, storage.deleted)
			assert.Equal(t, "https://cdn.test/new.png", *users.byID["u1"].ImageURL)
		})
	}
}

func TestUploadImage_FirstPhotoDeletesNothing(t *testing.T) {
	users := newFakeUserRepository()
	_ = users.Create(t.Context(), &domain.User{ID: "u1", Email: "a@example.com"})
	storage := &fakePhotoStorage{newURL: "https://cdn.test/new.png"}

	assert.Equal(t, http.StatusOK, uploadPhoto(t, users, storage))
	assert.Empty(t, storage.deleted)
}

func TestUploadImage_WithoutStorageFailsAndKeepsThePhoto(t *testing.T) {
	users := newFakeUserRepository()
	current := "https://lh3.googleusercontent.com/me"
	_ = users.Create(t.Context(), &domain.User{ID: "u1", Email: "a@example.com", ImageURL: &current})

	assert.Equal(t, http.StatusServiceUnavailable, uploadPhoto(t, users, noop.NewStorage()))
	assert.Equal(t, current, *users.byID["u1"].ImageURL)
}

// #618: an explicit empty imageUrl removes the photo; leaving it out never does.
func TestUpdateMe_RemovesThePhotoOnlyWhenAsked(t *testing.T) {
	cases := map[string]struct {
		body    string
		wantURL string
		deleted []string
	}{
		"other change": {`{"name":"Ana"}`, "https://cdn.test/old.png", nil},
		"null":         {`{"name":"Ana","imageUrl":null}`, "https://cdn.test/old.png", nil},
		"removed":      {`{"name":"Ana","imageUrl":""}`, "", []string{"https://cdn.test/old.png"}},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			users := newFakeUserRepository()
			current := "https://cdn.test/old.png"
			_ = users.Create(t.Context(), &domain.User{ID: "u1", Email: "a@example.com", ImageURL: &current})
			// A failed cleanup must not fail the request.
			storage := &fakePhotoStorage{deleteErr: assert.AnError}
			app := fiber.New()
			app.Put("/me", func(c *fiber.Ctx) error {
				c.Locals("userID", "u1")
				return NewUserHandler(users, storage).UpdateMe(c)
			})
			req := httptest.NewRequest(http.MethodPut, "/me", bytes.NewBufferString(tc.body))
			req.Header.Set("Content-Type", "application/json")
			resp, err := app.Test(req)
			require.NoError(t, err)

			assert.Equal(t, http.StatusOK, resp.StatusCode)
			assert.Equal(t, "Ana", users.byID["u1"].Name)
			assert.Equal(t, tc.deleted, storage.deleted)
			if tc.wantURL == "" {
				assert.Nil(t, users.byID["u1"].ImageURL)
			} else {
				assert.Equal(t, tc.wantURL, *users.byID["u1"].ImageURL)
			}
		})
	}
}

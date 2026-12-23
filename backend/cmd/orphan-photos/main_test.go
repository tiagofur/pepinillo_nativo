package main

import (
	"bytes"
	"context"
	"testing"
	"time"

	"github.com/stretchr/testify/assert"

	"pepinillo/backend/internal/adapters/storage/minio"
)

const (
	alive   = "11111111-1111-4111-8111-111111111111"
	deleted = "22222222-2222-4222-8222-222222222222"
	gone    = "33333333-3333-4333-8333-333333333333"
)

type fakePhotos struct {
	images   []minio.ProfileImage
	removed  []string
	failUser string
}

func (f *fakePhotos) ListProfileImages(context.Context) ([]minio.ProfileImage, error) {
	return f.images, nil
}

func (f *fakePhotos) DeleteProfileImages(_ context.Context, userID string) error {
	if userID == f.failUser {
		return assert.AnError
	}
	f.removed = append(f.removed, userID)
	return nil
}

type fakeAccounts struct {
	ids map[string]bool
	err error
}

func (f fakeAccounts) ExistingIDs(context.Context, []string) (map[string]bool, error) {
	return f.ids, f.err
}

func photos(userIDs ...string) *fakePhotos {
	f := &fakePhotos{}
	for _, id := range userIDs {
		f.images = append(f.images, minio.ProfileImage{UserID: id, Size: 1 << 20, LastModified: time.Date(2026, 5, 2, 0, 0, 0, 0, time.UTC)})
	}
	return f
}

var accounts = fakeAccounts{ids: map[string]bool{alive: true}}

func TestRun_ListsWithoutDeleting(t *testing.T) {
	store := photos(alive, deleted, deleted, gone, "not-an-account")
	var out bytes.Buffer

	assert.NoError(t, run(context.Background(), store, accounts, 0, &out))

	assert.Empty(t, store.removed)
	assert.Contains(t, out.String(), "Fotos huérfanas: 3, de 2 cuentas eliminadas (3.0 MB)")
	assert.Contains(t, out.String(), "nombre inesperado (no se tocan): 1")
	assert.Contains(t, out.String(), "cuenta "+deleted+": 2 foto(s), la última del 2026-05-02")
	assert.Contains(t, out.String(), "-delete 3")
	assert.NotContains(t, out.String(), alive)
}

func TestRun_DeletesOnlyOrphansWhenTheCountMatches(t *testing.T) {
	store := photos(alive, deleted, deleted, gone, "not-an-account")
	var out bytes.Buffer

	assert.NoError(t, run(context.Background(), store, accounts, 3, &out))

	assert.Equal(t, []string{deleted, gone}, store.removed)
	assert.Contains(t, out.String(), "Borradas 3 fotos.")
}

func TestRun_RefusesToDelete(t *testing.T) {
	cases := map[string]struct {
		store    *fakePhotos
		accounts fakeAccounts
		count    int
	}{
		"different count":         {photos(alive, deleted), accounts, 2},
		"no photo has an account": {photos(deleted, gone), fakeAccounts{}, 2},
		"accounts cannot be read": {photos(alive, deleted), fakeAccounts{err: assert.AnError}, 1},
	}
	for name, tc := range cases {
		t.Run(name, func(t *testing.T) {
			assert.Error(t, run(context.Background(), tc.store, tc.accounts, tc.count, &bytes.Buffer{}))
			assert.Empty(t, tc.store.removed)
		})
	}
}

func TestRun_ReportsAPartialDeletion(t *testing.T) {
	store := photos(alive, deleted, gone)
	store.failUser = gone

	err := run(context.Background(), store, accounts, 2, &bytes.Buffer{})

	assert.ErrorIs(t, err, assert.AnError)
	assert.ErrorContains(t, err, "1 de 2")
}

func TestRun_NothingToDelete(t *testing.T) {
	var out bytes.Buffer
	assert.NoError(t, run(context.Background(), photos(alive), accounts, 0, &out))
	assert.Contains(t, out.String(), "No hay nada que borrar.")
}

func TestStart_RejectsBadArguments(t *testing.T) {
	for _, args := range [][]string{{"-delete", "-1"}, {"-delete"}, {"delete", "3"}} {
		assert.Error(t, start(context.Background(), args, &bytes.Buffer{}))
	}
}

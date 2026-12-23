package minio

import (
	"context"
	"fmt"
	"net/http"
	"net/http/httptest"
	"sort"
	"strings"
	"sync"
	"testing"

	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/require"
)

// fakeS3 implements the few S3 calls the storage makes.
type fakeS3 struct {
	mu         sync.Mutex
	objects    map[string]bool
	failDelete bool
}

func (f *fakeS3) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	f.mu.Lock()
	defer f.mu.Unlock()
	key := strings.TrimPrefix(strings.TrimPrefix(r.URL.Path, "/photos"), "/")
	switch {
	case r.URL.Query().Has("location"):
		fmt.Fprint(w, `<LocationConstraint xmlns="http://s3.amazonaws.com/doc/2006-03-01/"></LocationConstraint>`)
	case r.Method == http.MethodGet && key == "":
		fmt.Fprint(w, `<ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><IsTruncated>false</IsTruncated>`)
		for _, name := range f.sorted() {
			if strings.HasPrefix(name, r.URL.Query().Get("prefix")) {
				fmt.Fprintf(w, "<Contents><Key>%s</Key><Size>1</Size></Contents>", name)
			}
		}
		fmt.Fprint(w, "</ListBucketResult>")
	case r.Method == http.MethodDelete && f.failDelete:
		w.WriteHeader(http.StatusForbidden)
	case r.Method == http.MethodDelete:
		delete(f.objects, key)
		w.WriteHeader(http.StatusNoContent)
	}
}

func (f *fakeS3) sorted() []string {
	names := make([]string, 0, len(f.objects))
	for name := range f.objects {
		names = append(names, name)
	}
	sort.Strings(names)
	return names
}

func newTestStorage(t *testing.T, objects ...string) (*Storage, *fakeS3) {
	t.Helper()
	fake := &fakeS3{objects: map[string]bool{}}
	for _, name := range objects {
		fake.objects[name] = true
	}
	server := httptest.NewServer(fake)
	t.Cleanup(server.Close)
	storage, err := NewStorage(strings.TrimPrefix(server.URL, "http://"), "access", "secret", "photos", "https://cdn.test", false)
	require.NoError(t, err)
	return storage, fake
}

func TestDeleteProfileImages_RemovesOnlyThatUser(t *testing.T) {
	storage, fake := newTestStorage(t, "profiles/u1/1.jpg", "profiles/u1/2.png", "profiles/u10/1.jpg", "profiles/u2/1.jpg")

	require.NoError(t, storage.DeleteProfileImages(context.Background(), "u1"))

	assert.Equal(t, []string{"profiles/u10/1.jpg", "profiles/u2/1.jpg"}, fake.sorted())
}

func TestDeleteProfileImages_RejectsEmptyUser(t *testing.T) {
	storage, fake := newTestStorage(t, "profiles/u1/1.jpg")

	assert.Error(t, storage.DeleteProfileImages(context.Background(), ""))
	assert.Len(t, fake.objects, 1)
}

func TestDeleteProfileImages_ReportsFailure(t *testing.T) {
	storage, fake := newTestStorage(t, "profiles/u1/1.jpg")
	fake.failDelete = true

	assert.Error(t, storage.DeleteProfileImages(context.Background(), "u1"))
}

func TestDeleteProfileImage_IgnoresURLsOutsideTheUser(t *testing.T) {
	storage, fake := newTestStorage(t, "profiles/u1/1.jpg", "profiles/u1/2.jpg", "profiles/u2/1.jpg")

	for _, url := range []string{
		"https://lh3.googleusercontent.com/a/photo",
		"https://cdn.test/photos/profiles/u2/1.jpg",
		"https://cdn.test/photos/profiles/u1/",
		"https://cdn.test/photos/profiles/u1/../u2/1.jpg",
		"",
	} {
		require.NoError(t, storage.DeleteProfileImage(context.Background(), "u1", url))
	}
	assert.Len(t, fake.objects, 3)

	require.NoError(t, storage.DeleteProfileImage(context.Background(), "u1", "https://cdn.test/photos/profiles/u1/1.jpg"))
	assert.Equal(t, []string{"profiles/u1/2.jpg", "profiles/u2/1.jpg"}, fake.sorted())
}

func TestListProfileImages_ReturnsEveryAccountFolder(t *testing.T) {
	storage, _ := newTestStorage(t, "profiles/u1/1.jpg", "profiles/u1/2.jpg", "profiles/u2/1.jpg", "other/file.txt")

	images, err := storage.ListProfileImages(context.Background())

	require.NoError(t, err)
	var users []string
	for _, image := range images {
		users = append(users, image.UserID)
	}
	assert.Equal(t, []string{"u1", "u1", "u2"}, users)
}

func TestOpenStorage_DoesNotCreateAMissingBucket(t *testing.T) {
	created := false
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method == http.MethodPut {
			created = true
			return
		}
		w.WriteHeader(http.StatusNotFound)
	}))
	t.Cleanup(server.Close)

	_, err := OpenStorage(strings.TrimPrefix(server.URL, "http://"), "access", "secret", "photos", "", false)

	assert.Error(t, err)
	assert.False(t, created)
}

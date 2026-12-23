package minio

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"path"
	"strings"
	"time"

	miniogo "github.com/minio/minio-go/v7"
	"github.com/minio/minio-go/v7/pkg/credentials"
)

type Storage struct {
	client        *miniogo.Client
	bucket        string
	publicBaseURL string
}

// NewStorage connects to the bucket and creates it when it is missing.
func NewStorage(endpoint, accessKey, secretKey, bucket, publicBaseURL string, useSSL bool) (*Storage, error) {
	return connect(endpoint, accessKey, secretKey, bucket, publicBaseURL, useSSL, true)
}

// OpenStorage connects to a bucket that must already exist. Maintenance tools
// use it so that a wrong setting is an error instead of a new empty bucket.
func OpenStorage(endpoint, accessKey, secretKey, bucket, publicBaseURL string, useSSL bool) (*Storage, error) {
	return connect(endpoint, accessKey, secretKey, bucket, publicBaseURL, useSSL, false)
}

func connect(endpoint, accessKey, secretKey, bucket, publicBaseURL string, useSSL, create bool) (*Storage, error) {
	client, err := miniogo.New(endpoint, &miniogo.Options{
		Creds:  credentials.NewStaticV4(accessKey, secretKey, ""),
		Secure: useSSL,
	})
	if err != nil {
		return nil, err
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	exists, err := client.BucketExists(ctx, bucket)
	if err != nil {
		return nil, err
	}
	if !exists {
		if !create {
			return nil, fmt.Errorf("bucket %q does not exist", bucket)
		}
		if err := client.MakeBucket(ctx, bucket, miniogo.MakeBucketOptions{}); err != nil {
			return nil, err
		}
	}
	return &Storage{client: client, bucket: bucket, publicBaseURL: strings.TrimSuffix(publicBaseURL, "/")}, nil
}

// Ping verifies object-storage reachability (R1: health checks reuse the
// boot-built client instead of constructing a throwaway one per check).
func (s *Storage) Ping(ctx context.Context) error {
	_, err := s.client.BucketExists(ctx, s.bucket)
	return err
}

func (s *Storage) UploadProfileImage(ctx context.Context, userID, fileName, contentType string, data []byte) (string, error) {
	ext := path.Ext(fileName)
	if ext == "" {
		ext = ".bin"
	}
	objectName := fmt.Sprintf("%s%d%s", profilePrefix(userID), time.Now().UTC().UnixMilli(), ext)
	reader := bytes.NewReader(data)
	_, err := s.client.PutObject(ctx, s.bucket, objectName, reader, int64(len(data)), miniogo.PutObjectOptions{ContentType: contentType})
	if err != nil {
		return "", err
	}
	if s.publicBaseURL != "" {
		return fmt.Sprintf("%s/%s/%s", s.publicBaseURL, s.bucket, objectName), nil
	}
	return fmt.Sprintf("/%s/%s", s.bucket, objectName), nil
}

func (s *Storage) DeleteProfileImage(ctx context.Context, userID, imageURL string) error {
	objectName, ok := profileObjectName(s.bucket, userID, imageURL)
	if !ok {
		return nil
	}
	return s.client.RemoveObject(ctx, s.bucket, objectName, miniogo.RemoveObjectOptions{})
}

func (s *Storage) DeleteProfileImages(ctx context.Context, userID string) error {
	// An empty ID would widen the prefix to other users' images.
	if userID == "" {
		return errors.New("delete profile images: empty user id")
	}
	// Cancelling releases the listing goroutine if we return early.
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()
	for object := range s.client.ListObjects(ctx, s.bucket, miniogo.ListObjectsOptions{Prefix: profilePrefix(userID), Recursive: true}) {
		if object.Err != nil {
			return fmt.Errorf("list profile images: %w", object.Err)
		}
		if err := s.client.RemoveObject(ctx, s.bucket, object.Key, miniogo.RemoveObjectOptions{}); err != nil {
			return fmt.Errorf("remove profile image: %w", err)
		}
	}
	return nil
}

// ProfileImage is one stored photo and the account folder it belongs to.
type ProfileImage struct {
	UserID       string
	Size         int64
	LastModified time.Time
}

// ListProfileImages returns every stored profile photo.
func (s *Storage) ListProfileImages(ctx context.Context) ([]ProfileImage, error) {
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()
	var images []ProfileImage
	for object := range s.client.ListObjects(ctx, s.bucket, miniogo.ListObjectsOptions{Prefix: "profiles/", Recursive: true}) {
		if object.Err != nil {
			return nil, fmt.Errorf("list profile images: %w", object.Err)
		}
		userID, _, _ := strings.Cut(strings.TrimPrefix(object.Key, "profiles/"), "/")
		images = append(images, ProfileImage{UserID: userID, Size: object.Size, LastModified: object.LastModified})
	}
	return images, nil
}

func profilePrefix(userID string) string {
	return fmt.Sprintf("profiles/%s/", userID)
}

// profileObjectName maps a public image URL back to its object name. It only
// accepts objects inside the user's own prefix: imageUrl is client-editable, so
// it must never be able to point a deletion at someone else's image.
func profileObjectName(bucket, userID, imageURL string) (string, bool) {
	if userID == "" {
		return "", false
	}
	_, name, found := strings.Cut(imageURL, "/"+bucket+"/"+profilePrefix(userID))
	if !found || name == "" || strings.Contains(name, "/") {
		return "", false
	}
	return profilePrefix(userID) + name, true
}

package ports

import "context"

type FileStorage interface {
	UploadProfileImage(ctx context.Context, userID, fileName, contentType string, data []byte) (string, error)
	// DeleteProfileImage removes one uploaded image, given the URL returned by
	// UploadProfileImage. URLs that are not this user's own uploads (for example
	// a Google avatar) are ignored.
	DeleteProfileImage(ctx context.Context, userID, imageURL string) error
	// DeleteProfileImages removes every image the user has ever uploaded.
	DeleteProfileImages(ctx context.Context, userID string) error
	// Ping verifies backend connectivity without transferring objects.
	Ping(ctx context.Context) error
}

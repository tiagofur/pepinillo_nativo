package postgres

import (
	"context"
	"errors"
	"strings"
	"time"

	"github.com/google/uuid"
	"gorm.io/gorm"

	"pepinillo/backend/internal/domain"
	"pepinillo/backend/internal/ports"
)

type UserRepository struct {
	db *gorm.DB
}

func NewUserRepository(db *gorm.DB) *UserRepository {
	return &UserRepository{db: db}
}

func (r *UserRepository) Create(ctx context.Context, user *domain.User) error {
	return r.db.WithContext(ctx).Create(user).Error
}

func (r *UserRepository) GetByID(ctx context.Context, userID string) (*domain.User, error) {
	if _, err := uuid.Parse(userID); err != nil {
		// Non-UUID IDs cannot match any Postgres uuid primary key.
		return nil, nil
	}
	var user domain.User
	err := r.db.WithContext(ctx).Where("id = ?", userID).First(&user).Error
	if errors.Is(err, gorm.ErrRecordNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &user, nil
}

// ExistingIDs returns which of the given account IDs exist. Every ID must be a
// valid UUID.
func (r *UserRepository) ExistingIDs(ctx context.Context, ids []string) (map[string]bool, error) {
	existing := make(map[string]bool, len(ids))
	// Postgres accepts at most 65535 parameters in one query.
	const batch = 1000
	for start := 0; start < len(ids); start += batch {
		var found []string
		err := r.db.WithContext(ctx).Model(&domain.User{}).
			Where("id IN ?", ids[start:min(start+batch, len(ids))]).
			Pluck("id", &found).Error
		if err != nil {
			return nil, err
		}
		for _, id := range found {
			existing[id] = true
		}
	}
	return existing, nil
}

func (r *UserRepository) GetByEmail(ctx context.Context, email string) (*domain.User, error) {
	var user domain.User
	err := r.db.WithContext(ctx).Where("email = ?", email).First(&user).Error
	if errors.Is(err, gorm.ErrRecordNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &user, nil
}

func (r *UserRepository) Update(ctx context.Context, user *domain.User) error {
	// Omit sync_device_id: the binding is owned exclusively by the sync lane
	// (BindSyncDevice's guarded UPDATE). A GetByID → Save cycle from profile
	// edits must not revert a binding claimed concurrently (#942 review
	// P2-9, same B6 class as UpdateSubscription).
	return r.db.WithContext(ctx).Omit("sync_device_id").Save(user).Error
}

// UpdateSubscription writes ONLY the subscription columns (see port contract).
func (r *UserRepository) UpdateSubscription(ctx context.Context, userID, tier string, expiresAt *time.Time) error {
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"subscription_tier":       tier,
			"subscription_expires_at": expiresAt,
		}).Error
}

// SetStripeCustomer binds a Stripe customer to the account (web checkout).
func (r *UserRepository) SetStripeCustomer(ctx context.Context, userID, stripeCustomerID string) error {
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Update("stripe_customer_id", stripeCustomerID).Error
}

// UpdateStripeState writes ONLY the stripe_* columns (targeted write, B6).
func (r *UserRepository) UpdateStripeState(ctx context.Context, userID string, tier *string, expiresAt *time.Time) error {
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"stripe_tier":       tier,
			"stripe_expires_at": expiresAt,
		}).Error
}

func (r *UserRepository) GetByStripeCustomerID(ctx context.Context, stripeCustomerID string) (*domain.User, error) {
	var user domain.User
	err := r.db.WithContext(ctx).Where("stripe_customer_id = ?", stripeCustomerID).First(&user).Error
	if err != nil {
		if errors.Is(err, gorm.ErrRecordNotFound) {
			return nil, nil
		}
		return nil, err
	}
	return &user, nil
}

// BindSyncDevice claims the single-device backup binding (#942 S5). The
// WHERE clause is the race guard: only the first writer for an unbound
// user wins; later calls with a different device are no-ops.
func (r *UserRepository) BindSyncDevice(ctx context.Context, userID, deviceID string) error {
	if deviceID == "" {
		return nil // nothing to bind
	}
	return r.db.WithContext(ctx).Exec(
		`UPDATE users SET sync_device_id = ? WHERE id = ? AND (sync_device_id IS NULL OR sync_device_id = '')`,
		deviceID, userID,
	).Error
}

// SetRcAppUserID binds the RevenueCat app_user_id of a native purchase to
// the account (#953). NO release step: the unique partial index is the
// deterministic race guard — a concurrent claim of the same rc id hits
// duplicate-key and surfaces as ports.ErrRcAppUserIDTaken (the service
// rolls back its grant and answers 409). A release UPDATE here would let
// the racing claim silently unlink the winner's bind instead (judge round 2, P1).
func (r *UserRepository) SetRcAppUserID(ctx context.Context, userID, rcAppUserID string) error {
	err := r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Update("rc_app_user_id", rcAppUserID).Error
	if err != nil && (errors.Is(err, gorm.ErrDuplicatedKey) || strings.Contains(err.Error(), "duplicate key")) {
		return ports.ErrRcAppUserIDTaken
	}
	return err
}

// GetByRcAppUserID resolves webhook events carrying a non-UUID RC ID back
// to the bound buyer (#953). Unbound ID → (nil, nil), like Stripe lookup.
func (r *UserRepository) GetByRcAppUserID(ctx context.Context, rcAppUserID string) (*domain.User, error) {
	var user domain.User
	err := r.db.WithContext(ctx).Where("rc_app_user_id = ?", rcAppUserID).First(&user).Error
	if err != nil {
		if errors.Is(err, gorm.ErrRecordNotFound) {
			return nil, nil
		}
		return nil, err
	}
	return &user, nil
}

func (r *UserRepository) Delete(ctx context.Context, userID string) error {
	return r.db.WithContext(ctx).Where("id = ?", userID).Delete(&domain.User{}).Error
}

func (r *UserRepository) MarkEmailVerified(ctx context.Context, userID string) error {
	now := time.Now().UTC()
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"email_verified":    true,
			"email_verified_at": &now,
		}).Error
}

func (r *UserRepository) UpdateEmailPending(ctx context.Context, userID, newEmail string) error {
	now := time.Now().UTC()
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"pending_email":    &newEmail,
			"email_changed_at": &now,
		}).Error
}

func (r *UserRepository) ConfirmEmailChange(ctx context.Context, userID, newEmail string) error {
	now := time.Now().UTC()
	return r.db.WithContext(ctx).Transaction(func(tx *gorm.DB) error {
		if err := tx.Model(&domain.User{}).Where("id = ?", userID).
			Updates(map[string]any{
				"email":            newEmail,
				"pending_email":    nil,
				"email_changed_at": nil,
			}).Error; err != nil {
			return err
		}

		return tx.Model(&domain.User{}).Where("id = ?", userID).
			Update("email_verified_at", &now).Error
	})
}

func (r *UserRepository) RollbackEmailChange(ctx context.Context, userID string) error {
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"pending_email":    nil,
			"email_changed_at": nil,
		}).Error
}

func (r *UserRepository) GetByGoogleID(ctx context.Context, googleID string) (*domain.User, error) {
	var user domain.User
	err := r.db.WithContext(ctx).Where("google_id = ?", googleID).First(&user).Error
	if errors.Is(err, gorm.ErrRecordNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &user, nil
}

func (r *UserRepository) GetByAppleID(ctx context.Context, appleID string) (*domain.User, error) {
	var user domain.User
	err := r.db.WithContext(ctx).Where("apple_id = ?", appleID).First(&user).Error
	if errors.Is(err, gorm.ErrRecordNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &user, nil
}

func (r *UserRepository) LinkGoogleAccount(ctx context.Context, userID, googleID, email, name, picture string) error {
	now := time.Now().UTC()
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"google_id":      googleID,
			"google_email":   email,
			"google_name":    name,
			"google_picture": picture,
			"updated_at":     &now,
		}).Error
}

func (r *UserRepository) UnlinkGoogleAccount(ctx context.Context, userID string) error {
	now := time.Now().UTC()
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"google_id":      nil,
			"google_email":   nil,
			"google_name":    nil,
			"google_picture": nil,
			"updated_at":     &now,
		}).Error
}

func (r *UserRepository) LinkAppleAccount(ctx context.Context, userID, appleID, email, name string) error {
	now := time.Now().UTC()
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"apple_id":    appleID,
			"apple_email": email,
			"apple_name":  name,
			"updated_at":  &now,
		}).Error
}

func (r *UserRepository) UnlinkAppleAccount(ctx context.Context, userID string) error {
	now := time.Now().UTC()
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"apple_id":    nil,
			"apple_email": nil,
			"apple_name":  nil,
			"updated_at":  &now,
		}).Error
}

func (r *UserRepository) ConsumeAiCredit(ctx context.Context, userID string) (bool, error) {
	result := r.db.WithContext(ctx).Model(&domain.User{}).
		Where("id = ? AND ai_credits_balance > 0", userID).
		UpdateColumn("ai_credits_balance", gorm.Expr("ai_credits_balance - 1"))

	if result.Error != nil {
		return false, result.Error
	}
	return result.RowsAffected > 0, nil
}

// ClaimPurchaseToken atomically claims (platform, token) for userID (B1).
// The PRIMARY KEY makes the claim atomic under concurrency: exactly one
// claimant wins, and every later caller reads the same owner.
func (r *UserRepository) ClaimPurchaseToken(ctx context.Context, platform, token, userID string) (string, error) {
	var owner string
	err := r.db.WithContext(ctx).Transaction(func(tx *gorm.DB) error {
		if err := tx.Exec(`INSERT INTO purchase_claims (platform, purchase_token, user_id) VALUES (?, ?, ?)
			ON CONFLICT (platform, purchase_token) DO NOTHING`, platform, token, userID).Error; err != nil {
			return err
		}
		return tx.Raw(`SELECT user_id FROM purchase_claims WHERE platform = ? AND purchase_token = ?`, platform, token).Scan(&owner).Error
	})
	return owner, err
}

// ClaimWebhookEvent records a processed webhook event ID (B3). Redeliveries
// of an already-claimed ID report claimed=false so the caller can skip them.
func (r *UserRepository) ClaimWebhookEvent(ctx context.Context, eventID, source string) (bool, error) {
	res := r.db.WithContext(ctx).Exec(`INSERT INTO webhook_events (event_id, source) VALUES (?, ?)
		ON CONFLICT (event_id) DO NOTHING`, eventID, source)
	if res.Error != nil {
		return false, res.Error
	}
	return res.RowsAffected == 1, nil
}

// RefundAiCredit returns one credit after a failed generation (A5).
func (r *UserRepository) RefundAiCredit(ctx context.Context, userID string) error {
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		UpdateColumn("ai_credits_balance", gorm.Expr("ai_credits_balance + 1")).Error
}

func (r *UserRepository) RefreshAiCredits(ctx context.Context, userID string, amount int) error {
	now := time.Now().UTC()
	return r.db.WithContext(ctx).Model(&domain.User{}).Where("id = ?", userID).
		Updates(map[string]any{
			"ai_credits_balance":           amount,
			"ai_credits_last_refreshed_at": &now,
			"updated_at":                   &now,
		}).Error
}

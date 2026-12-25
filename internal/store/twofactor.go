package store

import "context"

// TOTPSecret returns the user's authenticator secret ("" = two-factor sign-in is off), or ErrSealed.
func (s *Store) TOTPSecret(ctx context.Context, userID int64) (secret string, err error) {
	if err = s.R.QueryRowContext(ctx, `SELECT totp_secret FROM users WHERE id = ?`, userID).Scan(&secret); err != nil {
		return "", err
	}
	return s.unseal(secret)
}

// EnableTwoFactor turns two-factor sign-in on. step is the time step of the code that proved
// the authenticator works; it can't be used again.
func (s *Store) EnableTwoFactor(ctx context.Context, userID int64, secret string, step int64, recovery [][]byte) error {
	return s.setTwoFactor(ctx, userID, secret, step, recovery)
}

func (s *Store) DisableTwoFactor(ctx context.Context, userID int64) error {
	return s.setTwoFactor(ctx, userID, "", 0, nil)
}

func (s *Store) setTwoFactor(ctx context.Context, userID int64, secret string, step int64, recovery [][]byte) error {
	tx, err := s.W.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, `UPDATE users SET totp_secret = ?, totp_step = ? WHERE id = ?`, s.seal(secret), step, userID); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM recovery_codes WHERE user_id = ?`, userID); err != nil {
		return err
	}
	for _, h := range recovery {
		if _, err := tx.ExecContext(ctx, `INSERT INTO recovery_codes (user_id, code_hash) VALUES (?, ?)`, userID, h); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// UseTOTPStep records a code's time step; false means it, or a later one, was already used.
func (s *Store) UseTOTPStep(ctx context.Context, userID, step int64) (bool, error) {
	return s.changed(ctx, `UPDATE users SET totp_step = ? WHERE id = ? AND totp_step < ?`, step, userID, step)
}

// UseRecoveryCode spends a recovery code; false means there is no such code.
func (s *Store) UseRecoveryCode(ctx context.Context, userID int64, hash []byte) (bool, error) {
	return s.changed(ctx, `DELETE FROM recovery_codes WHERE user_id = ? AND code_hash = ?`, userID, hash)
}

func (s *Store) changed(ctx context.Context, q string, args ...any) (bool, error) {
	res, err := s.W.ExecContext(ctx, q, args...)
	if err != nil {
		return false, err
	}
	n, err := res.RowsAffected()
	return n > 0, err
}

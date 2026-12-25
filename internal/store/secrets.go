package store

import (
	"context"
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"encoding/base64"
	"errors"
	"fmt"
	"io/fs"
	"log/slog"
	"os"
	"path/filepath"
	"strings"
)

// ── Secrets at rest ──────────────────────────────────────────
//
// Two-factor secrets, the SMTP and single sign-on passwords and people's tokens for other services
// have to be readable by the server, so they can't be hashed. They are encrypted with a key kept in
// a file next to the database that backups never contain: a leaked backup doesn't give them away.

const (
	keyFile      = "secret.key"
	sealedPrefix = "enc1:" // AES-256-GCM, base64(nonce | ciphertext)
)

// ErrSealed: the value was encrypted with another key (a backup restored without its secret.key).
var ErrSealed = errors.New("this secret can't be read: it was saved with a different secret.key")

func loadKey(dir string) (cipher.AEAD, error) {
	p := filepath.Join(dir, keyFile)
	raw, err := os.ReadFile(p)
	if errors.Is(err, fs.ErrNotExist) {
		key := make([]byte, 32)
		rand.Read(key)
		raw = []byte(base64.StdEncoding.EncodeToString(key) + "\n")
		// O_EXCL: a command run next to the server must not replace the key it just made.
		var f *os.File
		if f, err = os.OpenFile(p, os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0o600); err == nil {
			_, err = f.Write(raw)
			err = errors.Join(err, f.Sync(), f.Close())
		} else if errors.Is(err, fs.ErrExist) {
			raw, err = os.ReadFile(p)
		}
	}
	if err != nil {
		return nil, err
	}
	key, err := base64.StdEncoding.DecodeString(strings.TrimSpace(string(raw)))
	if err != nil || len(key) != 32 {
		return nil, fmt.Errorf("%s is damaged; put back the original, or delete it and enter the saved passwords again", p)
	}
	block, err := aes.NewCipher(key)
	if err != nil {
		return nil, err
	}
	return cipher.NewGCM(block)
}

// seal encrypts v. Empty values stay as they are: queries look for them.
func (s *Store) seal(v string) string {
	if v == "" || v == "{}" || v == "[]" {
		return v
	}
	nonce := make([]byte, s.key.NonceSize())
	rand.Read(nonce)
	return sealedPrefix + base64.StdEncoding.EncodeToString(s.key.Seal(nonce, nonce, []byte(v), nil))
}

func (s *Store) unseal(v string) (string, error) {
	enc, ok := strings.CutPrefix(v, sealedPrefix)
	if !ok {
		return v, nil
	}
	b, err := base64.StdEncoding.DecodeString(enc)
	if n := s.key.NonceSize(); err == nil && len(b) >= n {
		if plain, err := s.key.Open(nil, b[:n], b[n:], nil); err == nil {
			return string(plain), nil
		}
	}
	return "", ErrSealed
}

// unsealOr is unseal for settings that are simply not set up when they can't be read.
func (s *Store) unsealOr(v, def string) string {
	if plain, err := s.unseal(v); err == nil {
		return plain
	}
	return def
}

// sealStored encrypts what older versions stored as plain text and counts what this key can't read.
func (s *Store) sealStored(ctx context.Context) error {
	type value struct {
		table, col string
		id         any
		v          string
	}
	var plain []value
	s.Unreadable = 0
	for _, q := range [][3]string{
		{"users", "totp_secret", "1"},
		{"users", "notify", "1"},
		{"users", "integrations", "1"},
		{"automations", "actions", "1"},
		{"settings", "value", "key IN ('smtp_password', 'oidc_client_secret')"},
	} {
		rows, err := s.W.QueryContext(ctx, `SELECT rowid, `+q[1]+` FROM `+q[0]+` WHERE `+q[1]+` NOT IN ('', '{}', '[]') AND `+q[2])
		if err != nil {
			return err
		}
		for rows.Next() {
			v := value{table: q[0], col: q[1]}
			if err := rows.Scan(&v.id, &v.v); err != nil {
				rows.Close()
				return err
			}
			if !strings.HasPrefix(v.v, sealedPrefix) {
				plain = append(plain, v)
			} else if _, err := s.unseal(v.v); err != nil {
				s.Unreadable++
			}
		}
		rows.Close()
		if err := rows.Err(); err != nil {
			return err
		}
	}
	if s.Unreadable > 0 {
		slog.Warn("some saved passwords can't be read with this secret.key; copy the original into the data folder and restart, or enter them again", "count", s.Unreadable)
	}
	if len(plain) == 0 {
		return nil
	}
	// Overwrite the plain text in the file too, not just unlink it.
	if _, err := s.W.ExecContext(ctx, `PRAGMA secure_delete = ON`); err != nil {
		return err
	}
	defer s.W.ExecContext(ctx, `PRAGMA secure_delete = OFF`)
	tx, err := s.W.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, v := range plain {
		if _, err := tx.ExecContext(ctx, `UPDATE `+v.table+` SET `+v.col+` = ? WHERE rowid = ?`, s.seal(v.v), v.id); err != nil {
			return err
		}
	}
	if err := tx.Commit(); err != nil {
		return err
	}
	_, err = s.W.ExecContext(ctx, `PRAGMA wal_checkpoint(TRUNCATE)`)
	slog.Info("encrypted saved passwords and tokens", "count", len(plain))
	return err
}

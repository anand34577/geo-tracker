package store

import (
	"bytes"
	"compress/gzip"
	"context"
	"encoding/json"
	"errors"
	"io"
	"os"
	"path/filepath"
	"testing"
)

func TestSecretsAreEncrypted(t *testing.T) {
	ctx := context.Background()
	dir := t.TempDir()
	open := func(dir string) *Store {
		t.Helper()
		s, err := Open(ctx, dir)
		if err != nil {
			t.Fatal(err)
		}
		return s
	}
	s := open(dir)
	u, _ := s.CreateFirstAdmin(ctx, "a@example.com", "A", "x")
	pl := &Place{Name: "Home", Icon: "home", Lat: 1, Lon: 1, Radius: 50}
	s.CreatePlace(ctx, u.ID, pl)
	// As an older version stored them.
	s.W.Exec(`UPDATE users SET totp_secret = 'PLAIN-totp', notify = '{"t":"PLAIN-notify"}', integrations = '{"k":"PLAIN-immich"}'`)
	s.W.Exec(`INSERT INTO settings (key, value) VALUES ('smtp_password', 'PLAIN-smtp'), ('smtp_host', 'mail.example.com')`)
	s.W.Exec(`INSERT INTO automations (user_id, place_id, name, actions, created_at) VALUES (?, ?, 'x', '[{"token":"PLAIN-hook"}]', 1)`, u.ID, pl.ID)
	s.Close()

	check := func(s *Store, readable bool) {
		t.Helper()
		want := func(v, plain, empty string) {
			t.Helper()
			if !readable {
				plain = empty
			}
			if v != plain {
				t.Errorf("got %q, want %q", v, plain)
			}
		}
		totp, err := s.TOTPSecret(ctx, u.ID)
		if readable != (err == nil) || (!readable && !errors.Is(err, ErrSealed)) {
			t.Errorf("totp: %v", err)
		}
		want(totp, "PLAIN-totp", "")
		n, _ := s.UserNotify(ctx, u.ID)
		want(string(n), `{"t":"PLAIN-notify"}`, "{}")
		i, _ := s.Integrations(ctx, u.ID)
		want(i, `{"k":"PLAIN-immich"}`, "{}")
		st, _ := s.Settings(ctx)
		want(st["smtp_password"], "PLAIN-smtp", "")
		if st["smtp_host"] != "mail.example.com" {
			t.Errorf("host = %q", st["smtp_host"])
		}
		as, _ := s.Automations(ctx, u.ID)
		want(string(as[0].Actions), `[{"token":"PLAIN-hook"}]`, "[]")
		if got, _ := s.UserByID(ctx, u.ID); !got.TwoFactor {
			t.Error("two-factor sign-in looks off")
		}
	}
	s = open(dir)
	check(s, true)
	s.SetSettings(ctx, map[string]string{"oidc_client_secret": "PLAIN-oidc"})
	s.SetUserNotify(ctx, u.ID, json.RawMessage(`{"t":"PLAIN-notify"}`))
	backup := filepath.Join(dir, "backups", "x.db.gz")
	if err := s.Backup(ctx, backup); err != nil {
		t.Fatal(err)
	}
	s.Close()
	db, _ := os.ReadFile(filepath.Join(dir, dbFile))
	f, _ := os.Open(backup)
	zr, _ := gzip.NewReader(f)
	bk, _ := io.ReadAll(zr)
	f.Close()
	for name, b := range map[string][]byte{"database": db, "backup": bk} {
		if len(b) == 0 || bytes.Contains(b, []byte("PLAIN-")) {
			t.Errorf("%s (%d bytes) holds a secret in plain text", name, len(b))
		}
	}

	// The backup on another machine, without the key: nothing leaks, and two-factor stays on.
	other := t.TempDir()
	if err := StageRestore(ctx, other, backup); err != nil {
		t.Fatal(err)
	}
	s = open(other)
	check(s, false)
	if s.Unreadable != 6 {
		t.Errorf("unreadable = %d, want 6", s.Unreadable)
	}
	s.Close()
	// Bringing the key along brings everything back.
	key, _ := os.ReadFile(filepath.Join(dir, keyFile))
	os.WriteFile(filepath.Join(other, keyFile), key, 0o600)
	s = open(other)
	defer s.Close()
	check(s, true)
	if s.Unreadable != 0 {
		t.Errorf("unreadable = %d", s.Unreadable)
	}
}

func TestDamagedKeyIsReported(t *testing.T) {
	dir := t.TempDir()
	os.WriteFile(filepath.Join(dir, keyFile), []byte("oops"), 0o600)
	if s, err := Open(context.Background(), dir); err == nil {
		s.Close()
		t.Error("opened with a damaged key")
	}
}

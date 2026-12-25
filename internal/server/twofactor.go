package server

import (
	"context"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha1"
	"crypto/subtle"
	"encoding/base32"
	"encoding/binary"
	"fmt"
	"net/http"
	"net/url"
	"strings"
	"time"

	"geotracker/internal/store"
)

// ── Two-factor sign-in: TOTP (RFC 6238) and one-time recovery codes ──

const (
	totpPeriod    = 30 // seconds; with 6 digits and SHA-1, what every authenticator app supports
	totpSecretLen = 20
	recoveryCodes = 8
)

var b32 = base32.StdEncoding.WithPadding(base32.NoPadding)

func totpCode(key []byte, step int64) string {
	mac := hmac.New(sha1.New, key)
	binary.Write(mac, binary.BigEndian, uint64(step))
	sum := mac.Sum(nil)
	off := sum[len(sum)-1] & 0x0f
	return fmt.Sprintf("%06d", binary.BigEndian.Uint32(sum[off:])&0x7fffffff%1_000_000)
}

// totpStep returns the time step a code belongs to, allowing a clock that is 30 s off.
func totpStep(secret, code string, at time.Time) (int64, bool) {
	key, err := b32.DecodeString(secret)
	if err != nil || len(key) != totpSecretLen {
		return 0, false
	}
	now := at.Unix() / totpPeriod
	for step := now - 1; step <= now+1; step++ {
		if subtle.ConstantTimeCompare([]byte(totpCode(key, step)), []byte(code)) == 1 {
			return step, true
		}
	}
	return 0, false
}

// cleanCode drops the spaces and dashes people type or paste.
func cleanCode(code string) string {
	return strings.ToLower(strings.NewReplacer(" ", "", "-", "").Replace(code))
}

// secondFactor checks and spends an authenticator or recovery code.
func (s *Server) secondFactor(ctx context.Context, userID int64, secret, code string) (bool, error) {
	code = cleanCode(code)
	if secret != "" { // codes for an empty secret could be computed by anyone
		if step, ok := totpStep(secret, code, time.Now()); ok {
			return s.db.UseTOTPStep(ctx, userID, step)
		}
	}
	return s.db.UseRecoveryCode(ctx, userID, hashToken(code))
}

// newTwoFactor hands out a fresh secret. Nothing is saved until a code proves the app has it.
func (s *Server) newTwoFactor(w http.ResponseWriter, r *http.Request, u *store.User) {
	key := make([]byte, totpSecretLen)
	rand.Read(key)
	secret := b32.EncodeToString(key)
	otpauth := "otpauth://totp/" + url.PathEscape("GeoTracker:"+u.Email) + "?" + url.Values{"secret": {secret}, "issuer": {"GeoTracker"}}.Encode()
	w.Header().Set("Cache-Control", "no-store")
	writeJSON(w, http.StatusOK, map[string]string{"secret": secret, "url": otpauth})
}

const wrongPassword = "current password is wrong"

// confirmPassword guards sign-in settings (password, email, two-factor): a borrowed browser must
// not be enough, nor may it be used to guess the password. A wrong one is answered with status and msg.
func (s *Server) confirmPassword(w http.ResponseWriter, u *store.User, password string, status int, msg string) bool {
	if !s.logins.allow(fmt.Sprintf("confirm:%d", u.ID), 10, 15*time.Minute) {
		fail(w, http.StatusTooManyRequests, "too many attempts, try again in 15 minutes")
		return false
	}
	if !checkPassword(u.PasswordHash, password) {
		fail(w, status, msg)
		return false
	}
	return true
}

func (s *Server) enableTwoFactor(w http.ResponseWriter, r *http.Request, u *store.User) {
	var req struct {
		Secret   string `json:"secret"`
		Code     string `json:"code"`
		Password string `json:"password"`
	}
	if !decode(w, r, &req) {
		return
	}
	if u.TwoFactor {
		fail(w, http.StatusConflict, "two-factor sign-in is already on")
		return
	}
	if !s.confirmPassword(w, u, req.Password, http.StatusBadRequest, wrongPassword) {
		return
	}
	step, ok := totpStep(req.Secret, cleanCode(req.Code), time.Now())
	if !ok {
		fail(w, http.StatusBadRequest, "that code isn't right; check that your phone's clock is set automatically")
		return
	}
	codes, hashes := make([]string, recoveryCodes), make([][]byte, recoveryCodes)
	for i := range codes {
		c := newToken()[:16] // 64 random bits
		hashes[i] = hashToken(c)
		codes[i] = c[:4] + "-" + c[4:8] + "-" + c[8:12] + "-" + c[12:]
	}
	if err := s.db.EnableTwoFactor(r.Context(), u.ID, req.Secret, step, hashes); err != nil {
		internal(w, r, err)
		return
	}
	s.audit(r, u.ID, "2fa.on", "")
	w.Header().Set("Cache-Control", "no-store")
	writeJSON(w, http.StatusOK, map[string]any{"recovery_codes": codes})
}

func (s *Server) disableTwoFactor(w http.ResponseWriter, r *http.Request, u *store.User) {
	var req struct {
		Password string `json:"password"`
	}
	if !decode(w, r, &req) || !s.confirmPassword(w, u, req.Password, http.StatusBadRequest, wrongPassword) {
		return
	}
	if err := s.db.DisableTwoFactor(r.Context(), u.ID); err != nil {
		internal(w, r, err)
		return
	}
	s.audit(r, u.ID, "2fa.off", "")
	w.WriteHeader(http.StatusNoContent)
}

package server

import (
	"context"
	"fmt"
	"testing"
	"time"
)

// RFC 6238 appendix B, SHA-1, cut to the 6 digits authenticator apps show.
func TestTOTPCode(t *testing.T) {
	key := []byte("12345678901234567890")
	for at, want := range map[int64]string{59: "287082", 1111111109: "081804", 20000000000: "353130"} {
		if got := totpCode(key, at/totpPeriod); got != want {
			t.Errorf("code at %d = %s, want %s", at, got, want)
		}
	}
	secret := b32.EncodeToString(key)
	if _, ok := totpStep(secret, "287082", time.Unix(59+30, 0)); !ok {
		t.Error("a clock 30 s off must be tolerated")
	}
	if _, ok := totpStep(secret, "287082", time.Unix(59+90, 0)); ok {
		t.Error("an old code was accepted")
	}
	if _, ok := totpStep("", "000000", time.Now()); ok {
		t.Error("an empty secret was accepted")
	}
}

func TestTwoFactorSignIn(t *testing.T) {
	_, ts, db := newTestServer(t)
	ctx := context.Background()
	admin, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	const good = `"email":"ana@example.com","password":"correct horse"`
	login := func(rest string) (int, map[string]any) {
		resp, body := do(t, "POST", ts.URL+"/api/v1/auth/token", "", "{"+rest+"}")
		return resp.StatusCode, body
	}
	_, body := login(good)
	tok := body["token"].(string)

	_, body = do(t, "POST", ts.URL+"/api/v1/me/2fa/new", tok, `{}`)
	secret := body["secret"].(string)
	key, _ := b32.DecodeString(secret)
	step := time.Now().Unix() / totpPeriod
	enable := func(code, password string) (int, map[string]any) {
		resp, body := do(t, "POST", ts.URL+"/api/v1/me/2fa/enable", tok, fmt.Sprintf(`{"secret":%q,"code":%q,"password":%q}`, secret, code, password))
		return resp.StatusCode, body
	}
	if code, _ := enable(totpCode(key, step), "wrong"); code != 400 {
		t.Errorf("enabled without the password: %d", code)
	}
	if code, _ := enable("12345", "correct horse"); code != 400 {
		t.Errorf("enabled with a wrong code: %d", code)
	}
	code, body := enable(totpCode(key, step-1), "correct horse")
	if code != 200 {
		t.Fatalf("enable: %d %v", code, body)
	}
	recovery := body["recovery_codes"].([]any)[0].(string)

	for _, c := range []struct {
		name, body string
		want       int
	}{
		{"wrong password says nothing about the code", `"email":"ana@example.com","password":"nope nope nope"`, 401},
		{"no code", good, 428},
		{"wrong code", good + `,"code":"abc"`, 428},
		{"the code used to set it up", good + `,"code":"` + totpCode(key, step-1) + `"`, 428},
		{"right code, typed with a space", good + `,"code":"` + totpCode(key, step)[:3] + " " + totpCode(key, step)[3:] + `"`, 201},
		{"same code again", good + `,"code":"` + totpCode(key, step) + `"`, 428},
		{"recovery code", good + `,"code":"` + recovery + `"`, 201},
		{"recovery code again", good + `,"code":"` + recovery + `"`, 428},
	} {
		if got, body := login(c.body); got != c.want {
			t.Errorf("%s: %d %v, want %d", c.name, got, body, c.want)
		}
	}

	// Your own can't be switched off from the admin page, which doesn't ask for the password.
	if resp, _ := do(t, "PATCH", fmt.Sprintf("%s/api/v1/admin/users/%d", ts.URL, admin.ID), tok, `{"two_factor":false}`); resp.StatusCode != 409 {
		t.Errorf("admin switched off their own: %d", resp.StatusCode)
	}
	// Someone who lost their phone is helped there.
	kim, _ := db.CreateUser(ctx, "kim@example.com", "Kim", HashPassword("correct horse"), "user")
	db.EnableTwoFactor(ctx, kim.ID, secret, 0, nil)
	do(t, "PATCH", fmt.Sprintf("%s/api/v1/admin/users/%d", ts.URL, kim.ID), tok, `{"name":"Kim","two_factor":true}`)
	if u, _ := db.UserByID(ctx, kim.ID); !u.TwoFactor {
		t.Error("an ordinary edit turned two-factor off")
	}
	do(t, "PATCH", fmt.Sprintf("%s/api/v1/admin/users/%d", ts.URL, kim.ID), tok, `{"two_factor":false}`)
	if u, _ := db.UserByID(ctx, kim.ID); u.TwoFactor {
		t.Error("admin reset did not work")
	}
	if resp, _ := do(t, "POST", ts.URL+"/api/v1/me/2fa/disable", tok, `{"password":"correct horse"}`); resp.StatusCode != 204 {
		t.Errorf("disable: %d", resp.StatusCode)
	}
	if u, _ := db.UserByID(ctx, admin.ID); u.TwoFactor {
		t.Error("still on after disabling")
	}
}

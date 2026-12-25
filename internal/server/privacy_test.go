package server

import (
	"context"
	"fmt"
	"net/http"
	"strings"
	"sync"
	"testing"
	"time"

	"geotracker/internal/geo"
	"geotracker/internal/store"
	"geotracker/internal/timeline"
)

type privacyEnv struct {
	*testing.T
	url     string
	db      *store.Store
	ana     *store.User // the person being looked at; Kim looks
	t0      int64
	private int64 // Ana's private place at 52.60
	group   string
}

func newPrivacyEnv(t *testing.T, history int) *privacyEnv {
	_, ts, db := newTestServer(t)
	ctx := context.Background()
	ana, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	kim, _ := db.CreateUser(ctx, "kim@example.com", "Kim", "!", "user")
	db.CreateDeviceWithScopes(ctx, ana.ID, "app", "app", hashToken("ana"), "read,write")
	db.CreateDeviceWithScopes(ctx, kim.ID, "app", "app", hashToken("kim"), "read,write")
	_, g := do(t, "POST", ts.URL+"/api/v1/groups", "ana", `{"name":"Fam"}`)
	e := &privacyEnv{T: t, url: ts.URL + "/api/v1", db: db, ana: ana, t0: time.Now().UnixMilli() - 40*testHour, group: fmt.Sprintf("/groups/%.0f", g["id"])}
	do(t, "PUT", e.url+e.group+"/me", "ana", fmt.Sprintf(`{"share_live":true,"share_history_days":%d,"precision":"exact"}`, history))
	do(t, "POST", e.url+e.group+"/members", "ana", `{"email":"kim@example.com"}`)
	do(t, "PUT", e.url+e.group+"/me", "kim", `{"accept":true,"share_live":true}`)
	p := &store.Place{Name: "Clinic", Icon: "pin", Lat: 52.60, Lon: 13.4, Radius: 100, Private: true}
	if err := db.CreatePlace(ctx, ana.ID, p); err != nil {
		t.Fatal(err)
	}
	e.private = p.ID
	return e
}

func (e *privacyEnv) at(h float64) int64 { return e.t0 + int64(h*float64(testHour)) }

func (e *privacyEnv) kims(from, to float64) (visits, trips, points []any) {
	e.Helper()
	q := fmt.Sprintf("?user=%d&from=%d&to=%d", e.ana.ID, e.at(from), e.at(to))
	_, tl := do(e.T, "GET", e.url+"/timeline"+q, "kim", "")
	_, pt := do(e.T, "GET", e.url+"/points"+q, "kim", "")
	visits, _ = tl["visits"].([]any)
	trips, _ = tl["trips"].([]any)
	points, _ = pt["points"].([]any)
	return
}

func linkToken(link map[string]any) string {
	u, _ := link["url"].(string)
	return u[strings.LastIndex(u, "/")+1:]
}

// Asking for just the trip must not reveal when someone reached or left a private place.
func TestTripToPrivatePlaceStaysHidden(t *testing.T) {
	e := newPrivacyEnv(t, -1)
	seedTimeline(t, e.db, e.ana.ID, []timeline.Visit{
		{Start: e.at(0), End: e.at(8), Lat: 52.5, Lon: 13.4},
		{Start: e.at(9), End: e.at(10), Lat: 52.6, Lon: 13.4},
		{Start: e.at(11), End: e.at(12), Lat: 52.5, Lon: 13.4},
		{Start: e.at(13), End: e.at(14), Lat: 52.4, Lon: 13.4},
	}, []timeline.Trip{{Start: e.at(8), End: e.at(9), Mode: "drive"}, {Start: e.at(10), End: e.at(11), Mode: "drive"}, {Start: e.at(12), End: e.at(13), Mode: "drive"}})
	for _, r := range [][2]float64{{0, 14}, {8.2, 8.8}, {10.2, 10.8}, {7, 8.9}} {
		if _, trips, _ := e.kims(r[0], r[1]); len(trips) > 1 || (r[1] < 12 && len(trips) != 0) {
			t.Errorf("%v shows %v", r, trips)
		}
	}
	if visits, trips, _ := e.kims(0, 14); len(visits) != 3 || len(trips) != 1 {
		t.Errorf("whole period: %d visits, %d trips", len(visits), len(trips))
	}
	// Removing the visit from the timeline does not make the trips to it public.
	e.db.SaveVisitEdit(context.Background(), e.ana.ID, store.VisitEdit{Start: e.at(9), Hidden: true})
	if _, trips, _ := e.kims(8.2, 10.8); len(trips) != 0 {
		t.Errorf("trips to a removed private visit: %v", trips)
	}
}

// Ana's phone was off by 1 km, so she set the visit's place by hand. It is still private.
func TestVisitAssignedToPrivatePlaceStaysHidden(t *testing.T) {
	e := newPrivacyEnv(t, -1)
	ctx := context.Background()
	now := time.Now().UnixMilli()
	var pts []geo.Point
	for ts := now - 2*testHour; ts <= now; ts += testHour / 12 {
		pts = append(pts, geo.Point{TS: ts, Lat: 52.61, Lon: 13.4})
	}
	e.db.InsertPoints(ctx, e.ana.ID, 0, 0, pts)
	seedTimeline(t, e.db, e.ana.ID, []timeline.Visit{{Start: pts[0].TS, End: now - testHour/2, Lat: 52.61, Lon: 13.4}}, nil)
	live := func() any {
		var fam []map[string]any
		httpGet(t, e.url+"/family", "kim", &fam)
		return fam[0]["point"]
	}
	if v, _, p := e.kims(37, 41); len(v) != 1 || len(p) == 0 || live() == nil {
		t.Fatalf("setup: %d visits, %d points, live %v", len(v), len(p), live())
	}
	_, link := do(t, "POST", e.url+"/shares", "ana", `{"name":"x","kind":"live","precision":"exact","expires_in_hours":24}`)
	e.db.SaveVisitEdit(ctx, e.ana.ID, store.VisitEdit{Start: pts[0].TS, PlaceID: e.private})
	v, _, p := e.kims(37, 39.4)
	if len(v) != 0 || len(p) != 0 {
		t.Errorf("Kim sees %v %v", v, p)
	}
	if l := live(); l != nil { // the timeline ends half an hour before the newest fix
		t.Errorf("live position: %v", l)
	}
	_, sh := do(t, "GET", e.url+"/public/shares/"+linkToken(link), "", "")
	if sh["kind"] != "live" || sh["latest"] != nil {
		t.Errorf("link shows %v", sh["latest"])
	}
	if resp, _ := do(t, "GET", fmt.Sprintf("%s/timeline?from=0&to=%d", e.url, now), "ana", ""); resp.StatusCode != 200 {
		t.Errorf("own timeline: %d", resp.StatusCode)
	}
}

func TestSharedPeriodHidesTimesOutside(t *testing.T) {
	e := newPrivacyEnv(t, 1)
	seedTimeline(t, e.db, e.ana.ID, []timeline.Visit{{Start: e.at(0), End: e.at(30), Lat: 52.5, Lon: 13.4}}, nil)
	visits, _, _ := e.kims(0, 40)
	if len(visits) != 1 {
		t.Fatalf("visits = %v", visits)
	}
	if start := int64(visits[0].(map[string]any)["start"].(float64)); start < e.at(15.9) {
		t.Errorf("one day of history shows a visit from %.1f h before it", 16-float64(start-e.t0)/float64(testHour))
	}
	_, link := do(t, "POST", e.url+"/shares", "ana", fmt.Sprintf(`{"name":"x","kind":"range","from":%d,"to":%d,"precision":"exact","expires_in_hours":24}`, e.at(10), e.at(12)))
	_, sh := do(t, "GET", e.url+"/public/shares/"+linkToken(link), "", "")
	vs, _ := sh["visits"].([]any)
	if len(vs) != 1 {
		t.Fatalf("link: %v", sh)
	}
	if v := vs[0].(map[string]any); int64(v["start"].(float64)) != e.at(10) || int64(v["end"].(float64)) != e.at(12) {
		t.Errorf("link for 10–12 shows %v", v)
	}
}

func TestSharingPrecisionIsNeverRaisedSilently(t *testing.T) {
	e := newPrivacyEnv(t, 1)
	set := func(body string) (int, string) {
		resp, _ := do(t, "PUT", e.url+e.group+"/me", "ana", body)
		acc, _ := e.db.AccessTo(context.Background(), 2, e.ana.ID)
		return resp.StatusCode, map[bool]string{true: "approx", false: "exact"}[acc.Approx]
	}
	set(`{"share_live":true,"precision":"approx"}`)
	if code, p := set(`{"share_live":true}`); code != 204 || p != "approx" {
		t.Errorf("precision left out: %d %s", code, p)
	}
	if code, p := set(`{"share_live":true,"precision":"aprox"}`); code != 400 || p != "approx" {
		t.Errorf("typo: %d %s", code, p)
	}
}

// ── Account guards ───────────────────────────────────────────

func TestSetupIsCheapAndLimitedOnceDone(t *testing.T) {
	_, ts, db := newTestServer(t)
	db.CreateFirstAdmin(context.Background(), "ana@example.com", "Ana", HashPassword("correct horse"))
	body := `{"email":"x@example.com","name":"X","password":"long enough pw"}`
	start := time.Now()
	codes := map[int]int{}
	var mu sync.Mutex
	var wg sync.WaitGroup
	for range 40 {
		wg.Go(func() {
			resp, _ := do(t, "POST", ts.URL+"/api/v1/setup", "", body)
			mu.Lock()
			codes[resp.StatusCode]++
			mu.Unlock()
		})
	}
	wg.Wait()
	if codes[http.StatusConflict] != 20 || codes[http.StatusTooManyRequests] != 20 {
		t.Errorf("codes = %v", codes)
	}
	if d := time.Since(start); d > 2*time.Second {
		t.Errorf("40 refused setups took %v", d)
	}
}

func TestPasswordGuessingIsLimited(t *testing.T) {
	for name, c := range map[string][3]string{
		"password": {"POST", "/me/password", `{"current":"wrong one","new":"another long pw"}`},
		"email":    {"PATCH", "/me", `{"email":"b@example.com","password":"wrong one"}`},
	} {
		t.Run(name, func(t *testing.T) {
			_, ts, db := newTestServer(t)
			u, _ := db.CreateFirstAdmin(context.Background(), "ana@example.com", "Ana", HashPassword("correct horse"))
			tok := appToken(t, ts, u.Email)
			last := 0
			for range 11 {
				resp, _ := do(t, c[0], ts.URL+"/api/v1"+c[1], tok, c[2])
				last = resp.StatusCode
			}
			if last != http.StatusTooManyRequests {
				t.Errorf("11th guess: %d", last)
			}
		})
	}
}

func TestAdminChangesOwnSignInOnlyInSettings(t *testing.T) {
	_, ts, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	kim, _ := db.CreateUser(ctx, "kim@example.com", "Kim", "!", "user")
	tok := appToken(t, ts, u.Email)
	patch := func(id int64, body string) int {
		resp, _ := do(t, "PATCH", fmt.Sprintf("%s/api/v1/admin/users/%d", ts.URL, id), tok, body)
		return resp.StatusCode
	}
	for body, want := range map[string]int{`{"password":"stolen session"}`: 409, `{"email":"evil@example.com"}`: 409, `{"name":"Ana B","email":"ana@example.com","password":""}`: 200} {
		if got := patch(u.ID, body); got != want {
			t.Errorf("own %s: %d, want %d", body, got, want)
		}
	}
	if got := patch(kim.ID, `{"password":"a new password"}`); got != 200 {
		t.Errorf("someone else's: %d", got)
	}
}

func TestClientIPCollapsesForwardedIPv6(t *testing.T) {
	s, _, _ := newTestServer(t)
	ip := func(xff string) string {
		r, _ := http.NewRequest("GET", "/", nil)
		r.RemoteAddr = "127.0.0.1:1"
		r.Header.Set("X-Forwarded-For", xff)
		return s.clientIP(r)
	}
	if a, b := ip("2001:db8:1:2::1"), ip("2001:db8:1:2:ffff::9"); a != b {
		t.Errorf("one network, two keys: %s %s", a, b)
	}
}

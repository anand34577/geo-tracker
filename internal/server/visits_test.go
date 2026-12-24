package server

import (
	"context"
	"fmt"
	"math"
	"testing"
	"time"

	"geotracker/internal/geo"
)

func TestAddVisitByHand(t *testing.T) {
	s, ts, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	db.CreateDeviceWithScopes(ctx, u.ID, "app", "app", hashToken("tok"), "read,write")
	t0 := (time.Now().UnixMilli()/testHour - 48) * testHour
	at := func(h float64) int64 { return t0 + int64(h*float64(testHour)) }
	stay := func(from, to, lat float64) (pts []geo.Point) {
		for ts := at(from); ts <= at(to); ts += testHour / 6 {
			pts = append(pts, geo.Point{TS: ts, Lat: lat, Lon: 13.4})
		}
		return
	}
	db.InsertPoints(ctx, u.ID, 0, 0, append(stay(0, 2, 52.50), stay(9, 11, 52.50)...)) // home, phone off 2–9
	s.processTimelines(ctx)
	add := func(from, to, lat float64) int {
		resp, _ := do(t, "POST", ts.URL+"/api/v1/visits", "tok", fmt.Sprintf(`{"start":%d,"end":%d,"lat":%f,"lon":13.4}`, at(from), at(to), lat))
		return resp.StatusCode
	}
	for name, c := range map[string]struct {
		from, to, lat float64
		want          int
	}{
		"during recorded data": {1, 3, 52.55, 409},
		"too short":            {4, 4.01, 52.55, 400},
		"backwards":            {5, 4, 52.55, 400},
		"in the future":        {47, 60, 52.55, 400},
		"no such place":        {4, 5, 99, 400},
	} {
		if got := add(c.from, c.to, c.lat); got != c.want {
			t.Errorf("%s: %d, want %d", name, got, c.want)
		}
	}
	if got := add(4, 5, 52.55); got != 201 {
		t.Fatalf("add: %d", got)
	}
	s.processTimelines(ctx)
	visits, _, _ := db.Timeline(ctx, u.ID, 0, math.MaxInt64)
	if len(visits) != 3 {
		t.Fatalf("visits = %+v", visits)
	}
	// The phone stayed silent until 9, but the user said it ended at 5.
	if v := visits[1]; !v.Manual || v.Edited || v.Start != at(4) || v.End != at(5) {
		t.Errorf("manual visit = %+v", v)
	}
	if later, _, _ := db.Timeline(ctx, u.ID, at(6), at(8)); len(later) != 0 {
		t.Errorf("a visit that ended at 5 shows up at 6: %+v", later)
	}

	if resp, _ := do(t, "DELETE", fmt.Sprintf("%s/api/v1/visits/%d", ts.URL, at(0)), "tok", ""); resp.StatusCode != 404 {
		t.Errorf("deleted a detected visit: %d", resp.StatusCode)
	}
	if resp, _ := do(t, "DELETE", fmt.Sprintf("%s/api/v1/visits/%d", ts.URL, at(4)), "tok", ""); resp.StatusCode != 204 {
		t.Errorf("remove: %d", resp.StatusCode)
	}
	s.processTimelines(ctx)
	if n, _ := db.CountPoints(ctx, u.ID, at(3), at(8), 0); n != 0 {
		t.Errorf("%d points left behind", n)
	}
	if visits, _, _ := db.Timeline(ctx, u.ID, 0, math.MaxInt64); len(visits) != 1 {
		t.Errorf("after removing = %+v", visits)
	}
}

// Retention deletes points but keeps the visits made from them. Adding an older visit must
// not trigger a rebuild that wipes those.
func TestAddVisitKeepsHistoryWithoutPoints(t *testing.T) {
	s, ts, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	db.CreateDeviceWithScopes(ctx, u.ID, "app", "app", hashToken("tok"), "read,write")
	t0 := (time.Now().UnixMilli()/testHour - 72) * testHour
	db.InsertPoints(ctx, u.ID, 0, 0, []geo.Point{{TS: t0, Lat: 52.5, Lon: 13.4}, {TS: t0 + testHour, Lat: 52.5, Lon: 13.4}})
	s.processTimelines(ctx)
	db.W.ExecContext(ctx, `DELETE FROM points`) // what retention does
	resp, _ := do(t, "POST", ts.URL+"/api/v1/visits", "tok", fmt.Sprintf(`{"start":%d,"end":%d,"lat":52.6,"lon":13.4}`, t0-5*testHour, t0-4*testHour))
	if resp.StatusCode != 409 {
		t.Errorf("add before kept history: %d", resp.StatusCode)
	}
	s.processTimelines(ctx)
	if visits, _, _ := db.Timeline(ctx, u.ID, 0, math.MaxInt64); len(visits) != 1 {
		t.Errorf("kept history = %+v", visits)
	}
	// After it, there is nothing to lose.
	resp, _ = do(t, "POST", ts.URL+"/api/v1/visits", "tok", fmt.Sprintf(`{"start":%d,"end":%d,"lat":52.6,"lon":13.4}`, t0+5*testHour, t0+6*testHour))
	s.processTimelines(ctx)
	if visits, _, _ := db.Timeline(ctx, u.ID, 0, math.MaxInt64); resp.StatusCode != 201 || len(visits) != 2 {
		t.Errorf("add after = %d, %+v", resp.StatusCode, visits)
	}
}

func TestVisitNotes(t *testing.T) {
	s, ts, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	db.CreateDeviceWithScopes(ctx, u.ID, "app", "app", hashToken("tok"), "read,write")
	t0 := time.Now().UnixMilli() - 5*testHour
	db.InsertPoints(ctx, u.ID, 0, 0, []geo.Point{{TS: t0, Lat: 52.5, Lon: 13.4}, {TS: t0 + testHour, Lat: 52.5, Lon: 13.4}})
	s.processTimelines(ctx)
	if resp, _ := do(t, "PATCH", ts.URL+"/api/v1/visits", "tok", fmt.Sprintf(`{"start":%d,"note":" Lunch with Mia "}`, t0)); resp.StatusCode != 200 {
		t.Fatalf("note: %d", resp.StatusCode)
	}
	if visits, _, _ := db.Timeline(ctx, u.ID, 0, math.MaxInt64); len(visits) != 1 || visits[0].Note != "Lunch with Mia" || visits[0].Edited {
		t.Errorf("visits = %+v", visits)
	}

	// Someone who may read the whole history still doesn't get the notes.
	kim, _ := db.CreateUser(ctx, "kim@example.com", "Kim", "!", "user")
	db.CreateDeviceWithScopes(ctx, kim.ID, "app", "app", hashToken("kim"), "read,write")
	_, g := do(t, "POST", ts.URL+"/api/v1/groups", "tok", `{"name":"Fam"}`)
	group := fmt.Sprintf("%s/api/v1/groups/%.0f", ts.URL, g["id"])
	do(t, "PUT", group+"/me", "tok", `{"share_live":true,"share_history_days":-1,"precision":"exact"}`)
	do(t, "POST", group+"/members", "tok", `{"email":"kim@example.com"}`)
	do(t, "PUT", group+"/me", "kim", `{"accept":true,"share_live":true}`)
	resp, body := do(t, "GET", fmt.Sprintf("%s/api/v1/timeline?user=%d", ts.URL, u.ID), "kim", "")
	if resp.StatusCode != 200 {
		t.Fatalf("family timeline: %d %v", resp.StatusCode, body)
	}
	if v := body["visits"].([]any)[0].(map[string]any); v["note"] != nil {
		t.Errorf("a family member can read the note: %v", v)
	}
}

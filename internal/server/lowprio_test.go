package server

import (
	"context"
	"encoding/json"
	"fmt"
	"math"
	"net/http"
	"os"
	"strings"
	"testing"
	"time"

	"geotracker/internal/geo"
	"geotracker/internal/store"
)

func TestImportSaysWhatIsWrong(t *testing.T) {
	s, _, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	os.MkdirAll(s.importPath(0)+"/..", 0o755)
	run := func(name, body string) *store.Import {
		t.Helper()
		id, err := db.CreateImport(ctx, u.ID, name)
		if err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(s.importPath(id), []byte(body), 0o600); err != nil {
			t.Fatal(err)
		}
		imp, err := db.NextImport(ctx)
		if err != nil || imp == nil {
			t.Fatal(err)
		}
		s.runImport(ctx, imp)
		return imp
	}
	for _, c := range [][3]string{
		{"photo.zip", "\xff\xd8\xff\xe0JFIF", "isn't a supported location file"},
		{"empty.json", "", "isn't a supported location file"},
		{"empty.csv", "", "isn't a supported location file"},
		{"empty.gpx", "", "no locations with a time"},
		{"none.json", "[]", "no locations with a time"},
		{"far.csv", "time,lat,lon\n2024-01-01T00:00:00Z,95,13\n", "usable position"},
	} {
		if imp := run(c[0], c[1]); imp.Status != "failed" || !strings.Contains(imp.Error, c[2]) {
			t.Errorf("%s: %s %q", c[0], imp.Status, imp.Error)
		}
	}
	// "inf" is not an altitude; the fix itself is fine.
	good := "time,lat,lon,altitude,battery\n2024-01-01T00:00:00Z,52.5,13.4,inf,900\n"
	if imp := run("a.csv", good); imp.Status != "done" || imp.Added != 1 {
		t.Fatalf("%+v", imp)
	}
	if imp := run("a.csv", good); imp.Status != "done" || imp.Duplicates != 1 {
		t.Errorf("same file again: %+v", imp)
	}
	db.W.Exec(`UPDATE points SET altitude = 9e999`) // as older versions stored it
	db.ForEachPoint(ctx, u.ID, 0, math.MaxInt64, 0, func(p geo.Point) error {
		if p.Altitude != nil || p.Battery != nil {
			t.Errorf("point = %+v", p)
		}
		_, err := json.Marshal(p)
		return err
	})
}

func TestFastClockDoesNotHideRealPosition(t *testing.T) {
	_, _, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	now := time.Now().UnixMilli()
	if (geo.Point{TS: now + 20*testHour, Lat: 1, Lon: 1}).Valid() {
		t.Error("20 hours ahead is accepted")
	}
	db.InsertPoints(ctx, u.ID, 0, 0, []geo.Point{{TS: now - 60_000, Lat: 52.5, Lon: 13.4}, {TS: now + 50*60_000, Lat: 1, Lon: 1}})
	if p, err := db.LatestPoint(ctx, u.ID); err != nil || p == nil || p.Lat != 52.5 {
		t.Errorf("latest = %+v %v", p, err)
	}
}

func TestTwoPhonesInTheSameSecond(t *testing.T) {
	_, _, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	a, _ := db.CreateDevice(ctx, u.ID, "a", "other", hashToken("a"))
	b, _ := db.CreateDevice(ctx, u.ID, "b", "other", hashToken("b"))
	ts := time.Now().UnixMilli() - 60_000
	here, there := []geo.Point{{TS: ts, Lat: 52.5, Lon: 13.4}}, []geo.Point{{TS: ts, Lat: 52.6, Lon: 13.4}}
	for _, c := range []struct {
		dev  int64
		pts  []geo.Point
		want int
	}{{a.ID, here, 1}, {b.ID, there, 1}, {a.ID, here, 0}, {b.ID, there, 0}, {b.ID, here, 0}} {
		if n, err := db.InsertPoints(ctx, u.ID, c.dev, 0, c.pts); err != nil || n != c.want {
			t.Errorf("device %d at %v: added %d, want %d (%v)", c.dev, c.pts[0].Lat, n, c.want, err)
		}
	}
}

func TestDeletedPeriodsAreListed(t *testing.T) {
	_, ts, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	db.CreateDeviceWithScopes(ctx, u.ID, "app", "app", hashToken("tok"), "read,write")
	t0 := time.Now().UnixMilli() - 10*testHour
	db.InsertPoints(ctx, u.ID, 0, 0, []geo.Point{{TS: t0, Lat: 1, Lon: 1}, {TS: t0 + 1000, Lat: 1, Lon: 1}, {TS: t0 + testHour, Lat: 1, Lon: 1}})
	db.DeletePoints(ctx, u.ID, 0, t0+2000)
	db.DeletePoints(ctx, u.ID, 0, 5) // nothing there
	var got []store.DeletedPeriod
	httpGet(t, ts.URL+"/api/v1/points/deleted", "tok", &got)
	if len(got) != 1 || got[0].From != t0 || got[0].To != t0+1000 {
		t.Fatalf("got %+v", got)
	}
	httpGet(t, fmt.Sprintf("%s/api/v1/points/deleted?after=%d", ts.URL, got[0].ID), "tok", &got)
	if len(got) != 0 {
		t.Errorf("after the last: %+v", got)
	}
}

func TestMessagesUseThePersonsTimeZone(t *testing.T) {
	at := time.Date(2026, 10, 2, 20, 30, 0, 0, time.UTC).UnixMilli()
	ev := autoEvent{Event: "arrive", User: &store.User{Prefs: json.RawMessage(`{"tz":"Asia/Kolkata"}`)}, Point: geo.Point{TS: at}}
	if v := ev.vars(); v["time"] != "02:00" || v["date"] != "2026-10-03" {
		t.Errorf("%s %s", v["date"], v["time"])
	}
	ev.User.Prefs = json.RawMessage(`{"tz":"Nowhere/Land"}`)
	if v := ev.vars(); v["time"] != time.UnixMilli(at).Format("15:04") {
		t.Errorf("unknown zone: %s", v["time"])
	}
}

func TestRecapCatchesUp(t *testing.T) {
	for day, want := range map[string]bool{"01 07:59": false, "01 08:00": true, "02 00:10": true, "07 23:00": true, "08 09:00": false} {
		at, _ := time.Parse("2006-01-02 15:04", "2026-10-"+day)
		if recapDue(at) != want {
			t.Errorf("%s: %v", day, !want)
		}
	}
}

func TestBackupDownloadIsAudited(t *testing.T) {
	_, ts, db := newTestServer(t)
	ctx := context.Background()
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	tok := appToken(t, ts, u.Email)
	_, b := do(t, "POST", ts.URL+"/api/v1/admin/backups", tok, "")
	req, _ := http.NewRequest("GET", fmt.Sprintf("%s/api/v1/admin/backups/%v", ts.URL, b["name"]), nil)
	req.Header.Set("Authorization", "Bearer "+tok)
	resp, err := http.DefaultClient.Do(req)
	if err != nil || resp.StatusCode != 200 {
		t.Fatalf("%v %v", resp, err)
	}
	resp.Body.Close()
	var n int
	db.R.QueryRow(`SELECT COUNT(*) FROM audit_log WHERE action = 'backup.download'`).Scan(&n)
	if n != 1 {
		t.Errorf("%d audit entries", n)
	}
}

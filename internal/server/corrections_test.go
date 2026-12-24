package server

import (
	"bytes"
	"context"
	"fmt"
	"math"
	"os"
	"strings"
	"testing"
	"time"

	"geotracker/internal/store"
	"geotracker/internal/timeline"
)

const testHour = int64(3_600_000)

// Corrections are work the user did by hand: the "complete" archive must bring them back on another server.
func TestArchiveKeepsCorrections(t *testing.T) {
	ctx := context.Background()
	src, _, srcDB := newTestServer(t)
	u, _ := srcDB.CreateFirstAdmin(ctx, "a@example.com", "A", HashPassword("correct horse"))
	t0 := time.Now().Add(-48 * time.Hour).UnixMilli()
	home := &store.Place{Name: "Home", Icon: "home", Lat: 52.52, Lon: 13.40, Radius: 75}
	srcDB.CreatePlace(ctx, u.ID, home)
	srcDB.SaveVisitEdit(ctx, u.ID, store.VisitEdit{Start: t0, Name: "घर", PlaceID: home.ID, Note: "New sofa", EndAt: t0 + testHour/2})
	srcDB.SaveVisitEdit(ctx, u.ID, store.VisitEdit{Start: t0 + testHour, Hidden: true})
	srcDB.SetTripMode(ctx, u.ID, t0+2*testHour, "train")

	var buf bytes.Buffer
	if err := src.writeExport(ctx, &buf, u, "native", 0, math.MaxInt64); err != nil {
		t.Fatal(err)
	}

	dst, _, dstDB := newTestServer(t)
	v, _ := dstDB.CreateFirstAdmin(ctx, "b@example.com", "B", HashPassword("correct horse"))
	dstDB.CreatePlace(ctx, v.ID, &store.Place{Name: "Other", Icon: "home", Lat: 1, Lon: 1, Radius: 75}) // shifts the ids
	dstDB.SaveVisitEdit(ctx, v.ID, store.VisitEdit{Start: t0 + testHour, Name: "Newer"})                // must win
	id, _ := dstDB.CreateImport(ctx, v.ID, "x.zip")
	os.MkdirAll(dst.cfg.DataDir+"/imports", 0o750)
	os.WriteFile(dst.importPath(id), buf.Bytes(), 0o600)
	imp, err := dstDB.NextImport(ctx)
	if err != nil {
		t.Fatal(err)
	}
	dst.runImport(ctx, imp)

	visits, trips, err := dstDB.Corrections(ctx, v.ID)
	if err != nil || len(visits) != 2 || len(trips) != 1 {
		t.Fatalf("corrections = %+v %+v %v", visits, trips, err)
	}
	places, _ := dstDB.Places(ctx, v.ID)
	if p := places[0]; visits[0].Name != "घर" || p.Name != "Home" || visits[0].PlaceID != p.ID {
		t.Errorf("first visit = %+v, places = %+v", visits[0], places)
	}
	if visits[0].Note != "New sofa" || visits[0].EndAt != t0+testHour/2 {
		t.Errorf("note or end time lost: %+v", visits[0])
	}
	if visits[1].Name != "Newer" || visits[1].Hidden {
		t.Errorf("the archive overwrote a newer correction: %+v", visits[1])
	}
	if trips[0].Mode != "train" {
		t.Errorf("trip mode = %+v", trips[0])
	}
}

func TestPlaceVisitsMemoriesAndRemoved(t *testing.T) {
	ctx := context.Background()
	_, ts, db := newTestServer(t)
	u, _ := db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	tok := appToken(t, ts, "ana@example.com")
	home := &store.Place{Name: "Home", Icon: "home", Lat: 52.52, Lon: 13.40, Radius: 75}
	db.CreatePlace(ctx, u.ID, home)

	noon := time.Date(2025, 7, 10, 12, 0, 0, 0, time.UTC)
	at := func(years int) int64 { return noon.AddDate(-years, 0, 0).UnixMilli() }
	if err := db.ReplaceTimeline(ctx, u.ID, 0, []timeline.Visit{
		{Start: at(2), End: at(2) + 3*testHour, Lat: 52.52, Lon: 13.40},
		{Start: at(1), End: at(1) + testHour, Lat: 52.52, Lon: 13.40},
		{Start: at(1) + 2*testHour, End: at(1) + 4*testHour, Lat: 48.1, Lon: 11.5},
	}, []timeline.Trip{{Start: at(1) + testHour, End: at(1) + 2*testHour, Distance: 5000, Mode: "drive"}}); err != nil {
		t.Fatal(err)
	}

	var spans [][2]int64
	if code, _ := httpGet(t, fmt.Sprintf("%s/api/v1/places/%d/visits", ts.URL, home.ID), tok, &spans); code != 200 || len(spans) != 2 || spans[0][0] != at(1) {
		t.Fatalf("place visits: %d %v", code, spans)
	}
	if code, _ := httpGet(t, ts.URL+"/api/v1/places/999/visits", tok, nil); code != 404 {
		t.Errorf("unknown place: %d", code)
	}

	var mem []memory
	httpGet(t, ts.URL+"/api/v1/memories?date=2025-07-10&tz=UTC", tok, &mem)
	if len(mem) != 2 || mem[0].Day != "2024-07-10" || mem[0].Years != 1 || mem[0].Distance != 5000 || len(mem[0].Places) != 1 || mem[0].Places[0] != "Home" {
		t.Fatalf("memories = %+v", mem)
	}
	if code, _ := httpGet(t, ts.URL+"/api/v1/memories?date=nope", tok, nil); code != 400 {
		t.Errorf("bad date: %d", code)
	}

	do(t, "PATCH", ts.URL+"/api/v1/visits", tok, fmt.Sprintf(`{"start":%d,"hidden":true}`, at(1)))
	var removed []struct {
		Start int64
		Name  string
	}
	q := fmt.Sprintf("%s/api/v1/visits/removed?from=%d&to=%d", ts.URL, at(1)-testHour, at(1)+testHour)
	httpGet(t, q, tok, &removed)
	if len(removed) != 1 || removed[0].Start != at(1) || removed[0].Name != "Home" {
		t.Fatalf("removed = %+v", removed)
	}
	do(t, "PATCH", ts.URL+"/api/v1/visits", tok, fmt.Sprintf(`{"start":%d,"hidden":false}`, at(1)))
	if httpGet(t, q, tok, &removed); len(removed) != 0 {
		t.Errorf("still listed after restoring: %+v", removed)
	}
}

func TestDeviceRenameAndCharacterLimits(t *testing.T) {
	ctx := context.Background()
	_, ts, db := newTestServer(t)
	db.CreateFirstAdmin(ctx, "ana@example.com", "Ana", HashPassword("correct horse"))
	other, _ := db.CreateUser(ctx, "eve@example.com", "Eve", HashPassword("correct horse"), "user")
	tok := appToken(t, ts, "ana@example.com")
	_, b := do(t, "POST", ts.URL+"/api/v1/devices", tok, `{"name":"Phone","client":"other"}`)
	id := int64(b["device"].(map[string]any)["id"].(float64))
	theirs, _ := db.CreateDevice(ctx, other.ID, "Eve's", "other", []byte("x"))

	rename := func(id int64, name string) int {
		resp, _ := do(t, "PATCH", fmt.Sprintf("%s/api/v1/devices/%d", ts.URL, id), tok, fmt.Sprintf(`{"name":%q}`, name))
		return resp.StatusCode
	}
	// 60 Devanagari letters are 180 bytes; the limit is characters.
	if code := rename(id, strings.Repeat("क", 60)); code != 204 {
		t.Errorf("60 characters: %d", code)
	}
	if code := rename(id, strings.Repeat("क", 61)); code != 400 {
		t.Errorf("61 characters: %d", code)
	}
	if code := rename(id, " "); code != 400 {
		t.Errorf("blank: %d", code)
	}
	if code := rename(theirs.ID, "Mine now"); code != 404 {
		t.Errorf("someone else's device: %d", code)
	}
}

func TestRecapTextUnitsAndPlurals(t *testing.T) {
	ins := &insightsOut{Distance: 16093.44, Places: 1, DaysTracked: 2,
		LongestTrip: &store.TripRow{Trip: timeline.Trip{Distance: 1609.344, Mode: "unknown"}},
		New:         &newThings{Places: []*placeStat{{}}, Cities: []*areaStat{}}}
	_, body := recapText(time.Date(2026, 3, 1, 0, 0, 0, 0, time.UTC), ins, "", true)
	for _, want := range []string{"10 mi travelled, 1 place, 2 days", "1 place, 0 cities", "Longest trip: 1.0 mi.\n"} {
		if !strings.Contains(body, want) {
			t.Errorf("missing %q in:\n%s", want, body)
		}
	}
}

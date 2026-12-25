package server

import (
	"context"
	"fmt"
	"math"
	"strings"
	"testing"
	"time"

	"geotracker/internal/geo"
	"geotracker/internal/store"
	"geotracker/internal/timeline"
)

// seedTimeline stores visits and trips as they are, without the points they'd be made from.
func seedTimeline(t *testing.T, db *store.Store, user int64, visits []timeline.Visit, trips []timeline.Trip) {
	t.Helper()
	for _, v := range visits {
		if _, err := db.W.Exec(`INSERT INTO visits (user_id, start_ts, end_ts, lat, lon, radius_m, points) VALUES (?, ?, ?, ?, ?, ?, ?)`,
			user, v.Start, v.End, v.Lat, v.Lon, v.Radius, v.Points); err != nil {
			t.Fatal(err)
		}
	}
	for _, tr := range trips {
		if _, err := db.W.Exec(`INSERT INTO trips (user_id, start_ts, end_ts, distance_m, mode, confidence) VALUES (?, ?, ?, ?, ?, ?)`,
			user, tr.Start, tr.End, tr.Distance, tr.Mode, tr.Confidence); err != nil {
			t.Fatal(err)
		}
	}
}

type rebuildEnv struct {
	*testing.T
	s  *Server
	db *store.Store
	id int64
	t0 int64
}

func newRebuildEnv(t *testing.T) *rebuildEnv {
	s, _, db := newTestServer(t)
	u, _ := db.CreateFirstAdmin(context.Background(), "ana@example.com", "Ana", HashPassword("correct horse"))
	return &rebuildEnv{t, s, db, u.ID, (time.Now().UnixMilli()/testHour - 24*60) * testHour}
}

func (e *rebuildEnv) at(h float64) int64 { return e.t0 + int64(h*float64(testHour)) }

// day records home 0–8, work 9–17 and home 18–24, with trips between, `days` days after t0.
func (e *rebuildEnv) day(days float64) {
	var pts []geo.Point
	b := days * 24
	stay := func(from, to, lat float64) {
		for ts := e.at(b + from); ts <= e.at(b+to); ts += testHour / 6 {
			pts = append(pts, geo.Point{TS: ts, Lat: lat, Lon: 13.4})
		}
	}
	move := func(from, a, z float64) {
		for i := 1.0; i < 12; i++ {
			pts = append(pts, geo.Point{TS: e.at(b + from + i/12), Lat: a + (z-a)*i/12, Lon: 13.4})
		}
	}
	stay(0, 8, 52.50)
	move(8, 52.50, 52.60)
	stay(9, 17, 52.60)
	move(17, 52.60, 52.50)
	stay(18, 23.9, 52.50)
	if _, err := e.db.InsertPoints(context.Background(), e.id, 0, 0, pts); err != nil {
		e.Fatal(err)
	}
}

// expire does what retention does.
func (e *rebuildEnv) expire(before float64) {
	e.db.W.Exec(`DELETE FROM points WHERE user_id = ? AND ts < ?`, e.id, e.at(before))
}

func (e *rebuildEnv) rebuildAll() {
	e.db.MarkDirty(context.Background(), e.id, 0)
	e.s.processTimelines(context.Background())
}

func (e *rebuildEnv) timeline() string {
	visits, trips, err := e.db.Timeline(context.Background(), e.id, 0, math.MaxInt64)
	if err != nil {
		e.Fatal(err)
	}
	h := func(ts int64) string { return fmt.Sprintf("%.1f", float64(ts-e.t0)/float64(testHour)) }
	var out []string
	for _, v := range visits {
		out = append(out, h(v.Start)+"-"+h(v.End))
	}
	out = append(out, "|")
	for _, t := range trips {
		out = append(out, h(t.Start)+"-"+h(t.End))
	}
	return strings.Join(out, " ")
}

func (e *rebuildEnv) same(what, want string) {
	e.Helper()
	if got := e.timeline(); got != want {
		e.Errorf("%s:\n got %s\nwant %s", what, got, want)
	}
}

func TestRebuildKeepsHistoryWithoutPoints(t *testing.T) {
	ctx := context.Background()
	for name, cut := range map[string]float64{
		"no points left": 99, "between visits": 8.0, "inside a visit": 12.3, "minutes before a visit ends": 16.95, "inside a trip": 17.5,
	} {
		t.Run(name, func(t *testing.T) {
			e := newRebuildEnv(t)
			e.day(0)
			e.s.processTimelines(ctx)
			want := e.timeline()
			if strings.Count(want, "-") != 5 {
				t.Fatalf("setup: %s", want)
			}
			e.expire(cut)
			e.rebuildAll()
			e.same("rebuild", want)
			e.db.MarkAllDirty(ctx) // a restart
			e.s.processTimelines(ctx)
			e.db.MarkAllDirty(ctx)
			e.s.processTimelines(ctx)
			e.same("two restarts", want)
		})
	}
}

func TestOlderDataKeepsHistoryWithoutPoints(t *testing.T) {
	ctx := context.Background()
	e := newRebuildEnv(t)
	e.day(10)
	e.day(20)
	e.s.processTimelines(ctx)
	want := e.timeline()
	e.expire(15 * 24)
	e.day(0) // an old import, or a phone that was offline for long
	e.s.processTimelines(ctx)
	got := e.timeline()
	if v, tr, _ := e.db.Timeline(ctx, e.id, e.at(9*24), math.MaxInt64); len(v) != 6 || len(tr) != 4 {
		t.Errorf("history after an old import: %d visits, %d trips\n got %s\nwant %s", len(v), len(tr), got, want)
	}
	if v, _, _ := e.db.Timeline(ctx, e.id, 0, e.at(24)); len(v) != 3 {
		t.Errorf("the old import made %d visits, want 3", len(v))
	}
	e.rebuildAll()
	e.same("again", got)
}

// A stay that outlasts the retention period must keep growing.
func TestKeptVisitGrows(t *testing.T) {
	ctx := context.Background()
	e := newRebuildEnv(t)
	stay := func(from, to float64) {
		var pts []geo.Point
		for h := from; h <= to; h++ {
			pts = append(pts, geo.Point{TS: e.at(h), Lat: 52.5, Lon: 13.4})
		}
		e.db.InsertPoints(ctx, e.id, 0, 0, pts)
		e.s.processTimelines(ctx)
	}
	stay(0, 40)
	e.expire(20)
	stay(41, 50)
	e.same("still there", "0.0-50.0 |")
	e.rebuildAll()
	e.same("rebuilt", "0.0-50.0 |")
}

func TestDeleteRangeIsComplete(t *testing.T) {
	ctx := context.Background()
	e := newRebuildEnv(t)
	e.day(0)
	e.s.processTimelines(ctx)
	e.db.SaveVisitEdit(ctx, e.id, store.VisitEdit{Start: e.at(9), Note: "secret"})
	e.expire(99)
	if n, v, err := e.db.DeletePoints(ctx, e.id, e.at(6), e.at(20)); err != nil || n != 0 || v == 0 {
		t.Errorf("points %d, visits %d, %v", n, v, err)
	}
	e.rebuildAll()
	e.same("the parts outside the range stay", "0.0-6.0 20.0-23.8 |")
	if ed, _ := e.db.VisitEditAt(ctx, e.id, e.at(9)); ed.Note != "" {
		t.Error("the note is still there")
	}

	// With points, the same range leaves the same rest.
	e = newRebuildEnv(t)
	e.day(0)
	e.s.processTimelines(ctx)
	e.db.DeletePoints(ctx, e.id, e.at(6)+1, e.at(20)-1)
	e.s.processTimelines(ctx)
	if v, tr, _ := e.db.Timeline(ctx, e.id, 0, math.MaxInt64); len(tr) != 0 || v[0].Start != e.at(0) || v[len(v)-1].End < e.at(23.8) {
		t.Errorf("after deleting recorded data: %s", e.timeline())
	}
	e.db.DeletePoints(ctx, e.id, 0, math.MaxInt64)
	e.s.processTimelines(ctx)
	e.same("everything", "|")
}

func TestUndoImportRemovesItsTimeline(t *testing.T) {
	ctx := context.Background()
	e := newRebuildEnv(t)
	e.day(0)
	e.s.processTimelines(ctx)
	want := e.timeline()
	imp, err := e.db.CreateImport(ctx, e.id, "x.gpx")
	if err != nil {
		t.Fatal(err)
	}
	var pts []geo.Point
	for h := -5.0; h < 0; h += 0.5 {
		pts = append(pts, geo.Point{TS: e.at(h), Lat: 48 + math.Floor(h/2), Lon: 2})
	}
	e.db.InsertPoints(ctx, e.id, 0, imp, pts)
	e.s.processTimelines(ctx)
	if e.timeline() == want {
		t.Fatal("the import changed nothing")
	}
	if err := e.db.DeleteImport(ctx, e.id, imp); err != nil {
		t.Fatal(err)
	}
	e.s.processTimelines(ctx)
	e.same("undone", want)
}

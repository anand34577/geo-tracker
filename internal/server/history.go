package server

import (
	"context"
	"encoding/json"
	"fmt"
	"log/slog"
	"math"
	"net/http"
	"sort"
	"strconv"
	"strings"
	"time"

	"geotracker/internal/geo"
	"geotracker/internal/store"
)

// ── Timeline corrections: rename, re-place, delete, merge ────

// maxNote is in characters.
const maxNote = 2000

// patchVisit changes the user's correction of one visit. Fields left out keep their value;
// place_id 0 = automatic, -1 = "not one of my places".
func (s *Server) patchVisit(w http.ResponseWriter, r *http.Request, u *store.User) {
	var req struct {
		Start   int64   `json:"start"`
		Name    *string `json:"name"`
		PlaceID *int64  `json:"place_id"`
		Hidden  *bool   `json:"hidden"`
		MergeTo *int64  `json:"merge_to"`
		Note    *string `json:"note"`
	}
	if !decode(w, r, &req) {
		return
	}
	if req.Start <= 0 {
		fail(w, http.StatusBadRequest, "missing visit start")
		return
	}
	if ok, err := s.db.VisitExists(r.Context(), u.ID, req.Start); err != nil {
		internal(w, r, err)
		return
	} else if !ok {
		fail(w, http.StatusNotFound, "no visit starts at that time")
		return
	}
	e, err := s.db.VisitEditAt(r.Context(), u.ID, req.Start)
	if err != nil {
		internal(w, r, err)
		return
	}
	if req.Name != nil {
		if e.Name = strings.TrimSpace(*req.Name); tooLong(e.Name, 80) {
			fail(w, http.StatusBadRequest, "names can be up to 80 characters")
			return
		}
	}
	if req.Note != nil {
		if e.Note = strings.TrimSpace(*req.Note); tooLong(e.Note, maxNote) {
			fail(w, http.StatusBadRequest, "notes can be up to 2000 characters")
			return
		}
	}
	if req.PlaceID != nil {
		e.PlaceID, e.NoPlace = max(*req.PlaceID, 0), *req.PlaceID < 0
		if e.PlaceID > 0 {
			if _, err := s.db.PlaceByID(r.Context(), u.ID, e.PlaceID); err != nil {
				fail(w, http.StatusBadRequest, "unknown place")
				return
			}
		}
	}
	if req.Hidden != nil {
		e.Hidden = *req.Hidden
	}
	if req.MergeTo != nil {
		if *req.MergeTo != 0 && *req.MergeTo <= req.Start {
			fail(w, http.StatusBadRequest, "a merge must end after the visit starts")
			return
		}
		e.MergeTo = *req.MergeTo
	}
	if err := s.db.SaveVisitEdit(r.Context(), u.ID, e); err != nil {
		internal(w, r, err)
		return
	}
	// Places' visit counts and insights read the corrected timeline too.
	s.hub.Publish(u.ID, "timeline", map[string]any{"from": req.Start})
	writeJSON(w, http.StatusOK, e)
}

// removedVisits lists the visits the user deleted from their timeline in a range, so they can be put back.
func (s *Server) removedVisits(w http.ResponseWriter, r *http.Request, u *store.User) {
	from, to, ok := timeRange(r)
	if !ok {
		fail(w, http.StatusBadRequest, "invalid from/to")
		return
	}
	visits, err := s.db.RemovedVisits(r.Context(), u.ID, from, to)
	if err != nil {
		internal(w, r, err)
		return
	}
	places, err := s.db.Places(r.Context(), u.ID)
	if err != nil {
		internal(w, r, err)
		return
	}
	type removed struct {
		Start int64  `json:"start"`
		End   int64  `json:"end"`
		Name  string `json:"name"`
	}
	out := make([]removed, 0, len(visits))
	for _, v := range visits {
		_, ps := placeKey(places, v)
		out = append(out, removed{v.Start, v.End, ps.Name})
	}
	writeJSON(w, http.StatusOK, out)
}

// ── On this day ──────────────────────────────────────────────

type memory struct {
	Day      string   `json:"day"`
	Years    int      `json:"years"`
	Places   []string `json:"places"` // longest stays first
	Distance float64  `json:"distance"`
}

const (
	memoryYears  = 10
	memoryPlaces = 3
)

// memories summarizes the same calendar day (?date=yyyy-MM-dd) in earlier years.
func (s *Server) memories(w http.ResponseWriter, r *http.Request, u *store.User) {
	loc := tzParam(r)
	day, err := time.ParseInLocation(time.DateOnly, r.URL.Query().Get("date"), loc)
	if err != nil {
		fail(w, http.StatusBadRequest, "date must be yyyy-mm-dd")
		return
	}
	places, err := s.db.Places(r.Context(), u.ID)
	if err != nil {
		internal(w, r, err)
		return
	}
	out := []memory{}
	for n := 1; n <= memoryYears; n++ {
		d := time.Date(day.Year()-n, day.Month(), day.Day(), 0, 0, 0, 0, loc)
		if d.Day() != day.Day() {
			continue // 29 February
		}
		from, to := d.UnixMilli(), d.AddDate(0, 0, 1).UnixMilli()-1
		visits, trips, err := s.db.Timeline(r.Context(), u.ID, from, to)
		if err != nil {
			internal(w, r, err)
			return
		}
		m := memory{Day: d.Format(time.DateOnly), Years: n, Places: []string{}}
		stay := map[string]int64{}
		for _, v := range visits {
			if _, ps := placeKey(places, v); ps.Name != "" {
				stay[ps.Name] += min(v.End, to) - max(v.Start, from)
			}
		}
		for name := range stay {
			m.Places = append(m.Places, name)
		}
		sort.Slice(m.Places, func(i, j int) bool {
			a, b := m.Places[i], m.Places[j]
			if stay[a] != stay[b] {
				return stay[a] > stay[b]
			}
			return a < b
		})
		m.Places = m.Places[:min(len(m.Places), memoryPlaces)]
		for _, t := range trips {
			if t.Start >= from {
				m.Distance += t.Distance
			}
		}
		if len(visits)+len(trips) > 0 {
			out = append(out, m)
		}
	}
	writeJSON(w, http.StatusOK, out)
}

// ── "When was I last at …?" ──────────────────────────────────

type placeHit struct {
	Name      string  `json:"name"`
	Detail    string  `json:"detail,omitempty"` // city, or address
	PlaceID   int64   `json:"place_id,omitempty"`
	Icon      string  `json:"icon,omitempty"`
	Lat       float64 `json:"lat"`
	Lon       float64 `json:"lon"`
	Visits    int     `json:"visits"`
	TotalMs   int64   `json:"total_ms"`
	First     int64   `json:"first"`
	LastStart int64   `json:"last_start"`
	LastEnd   int64   `json:"last_end"`
}

// questionWords strip a natural question down to the place: "when was I last at the office?" → "office".
var questionWords = []string{"when was i last at", "when was i last in", "when did i last visit", "when did i last go to",
	"when was i at", "when did i visit", "last time at", "last time in", "last visit to", "how often at", "visits to"}

func searchNeedle(q string) string {
	q = strings.Trim(strings.ToLower(strings.TrimSpace(q)), "?!. ")
	for _, w := range questionWords {
		if strings.HasPrefix(q, w) {
			q = strings.TrimSpace(q[len(w):])
			break
		}
	}
	return strings.TrimPrefix(q, "the ")
}

// searchVisits finds places in the user's history by name, address or city, with when they were
// last (and first) there. ponytail: scans the whole history per query; ~4k visits a year keeps it instant.
func (s *Server) searchVisits(w http.ResponseWriter, r *http.Request, u *store.User) {
	needle := searchNeedle(r.URL.Query().Get("q"))
	if len([]rune(needle)) < 2 {
		writeJSON(w, http.StatusOK, []placeHit{})
		return
	}
	visits, _, err := s.db.Timeline(r.Context(), u.ID, 0, math.MaxInt64)
	if err != nil {
		internal(w, r, err)
		return
	}
	places, err := s.db.Places(r.Context(), u.ID)
	if err != nil {
		internal(w, r, err)
		return
	}
	hits := map[string]*placeHit{}
	for _, v := range visits {
		key, ps := placeKey(places, v)
		hay := strings.ToLower(ps.Name + " " + v.Address + " " + v.City + " " + v.Note)
		if !strings.Contains(hay, needle) {
			continue
		}
		h := hits[key]
		if h == nil {
			h = &placeHit{Name: ps.Name, Detail: v.City, PlaceID: ps.PlaceID, Icon: ps.Icon, Lat: ps.Lat, Lon: ps.Lon, First: v.Start}
			if h.Name == "" {
				h.Name = v.Address
			}
			hits[key] = h
		}
		h.Visits++
		h.TotalMs += v.End - v.Start
		if v.Start > h.LastStart {
			h.LastStart, h.LastEnd = v.Start, v.End
		}
	}
	out := make([]*placeHit, 0, len(hits))
	for _, h := range hits {
		if h.Name != "" {
			out = append(out, h)
		}
	}
	// Saved places first, then the most recent.
	sort.Slice(out, func(i, j int) bool {
		if (out[i].PlaceID != 0) != (out[j].PlaceID != 0) {
			return out[i].PlaceID != 0
		}
		return out[i].LastStart > out[j].LastStart
	})
	writeJSON(w, http.StatusOK, out[:min(len(out), 8)])
}

// ── Phone health: battery history and the times a phone went quiet ──

type quietSpell struct {
	From       int64  `json:"from"`
	To         int64  `json:"to"` // 0 = still quiet
	Reason     string `json:"reason"`
	BattBefore *int   `json:"batt_before"`
	BattAfter  *int   `json:"batt_after"`
	MovedM     int    `json:"moved_m"` // distance between the fixes either side
}

const quietAfter = 2 * time.Hour

// quietReason explains a silence from the fixes on either side of it:
// a flat battery, a phone lying still (most apps only report movement), or the phone moved
// without reporting (app stopped, no signal, location off).
func quietReason(before *store.DeviceFix, after *store.DeviceFix) (string, int) {
	if before.Battery != nil && *before.Battery <= 5 {
		return "battery", 0
	}
	if after == nil {
		return "silent", 0
	}
	moved := int(geo.Distance(before.Lat, before.Lon, after.Lat, after.Lon))
	if after.Battery != nil && before.Battery != nil && *before.Battery <= 15 && *after.Battery >= *before.Battery+20 {
		return "battery", moved // ran low, came back charged: it most likely died
	}
	if moved < 300 {
		return "stationary", moved
	}
	return "offline", moved
}

// deviceHealth: battery over the last ?days= (default 14, max 90) and every spell of 2 h+
// without a fix, with the likely reason.
func (s *Server) deviceHealth(w http.ResponseWriter, r *http.Request, u *store.User) {
	id := pathID(r)
	devices, err := s.db.Devices(r.Context(), u.ID)
	if err != nil {
		internal(w, r, err)
		return
	}
	var dev *store.Device
	for i := range devices {
		if devices[i].ID == id {
			dev = &devices[i]
		}
	}
	if dev == nil {
		fail(w, http.StatusNotFound, "device not found")
		return
	}
	days, _ := strconv.Atoi(r.URL.Query().Get("days"))
	if days <= 0 || days > 90 {
		days = 14
	}
	now := time.Now().UnixMilli()
	from := now - int64(days)*86_400_000
	fixes, err := s.db.DeviceFixes(r.Context(), u.ID, id, from, now)
	if err != nil {
		internal(w, r, err)
		return
	}
	prev, err := s.db.LastFixBefore(r.Context(), u.ID, id, from)
	if err != nil {
		internal(w, r, err)
		return
	}
	spells, battery := healthOf(prev, fixes, now)
	var quietMs int64
	for _, q := range spells {
		if q.Reason != "stationary" {
			quietMs += cmpOr(q.To, now) - max(q.From, from)
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"from":     from,
		"fixes":    len(fixes),
		"spells":   spells,
		"battery":  battery,
		"coverage": 1 - float64(quietMs)/float64(now-from), // share of the time the phone was reachable
	})
}

func cmpOr(v, def int64) int64 {
	if v == 0 {
		return def
	}
	return v
}

// healthOf finds the quiet spells in a device's fixes (newest first) and samples its battery
// every 30 minutes for the chart.
func healthOf(prev *store.DeviceFix, fixes []store.DeviceFix, now int64) ([]quietSpell, [][2]int64) {
	spells := []quietSpell{}
	battery := [][2]int64{}
	last := prev
	var bucket int64 = -1
	for i := range fixes {
		f := &fixes[i]
		if last != nil && f.TS-last.TS >= quietAfter.Milliseconds() {
			reason, moved := quietReason(last, f)
			spells = append(spells, quietSpell{From: last.TS, To: f.TS, Reason: reason, BattBefore: last.Battery, BattAfter: f.Battery, MovedM: moved})
		}
		if b := f.TS / 1_800_000; f.Battery != nil && b != bucket {
			bucket = b
			battery = append(battery, [2]int64{f.TS, int64(*f.Battery)})
		}
		last = f
	}
	if last != nil && now-last.TS >= quietAfter.Milliseconds() {
		reason, _ := quietReason(last, nil)
		spells = append(spells, quietSpell{From: last.TS, Reason: reason, BattBefore: last.Battery})
	}
	for i, j := 0, len(spells)-1; i < j; i, j = i+1, j-1 {
		spells[i], spells[j] = spells[j], spells[i]
	}
	return spells, battery
}

// ── Monthly recap notification ───────────────────────────────

// sendMonthlyRecaps sends last month's recap once, on the morning of the 1st (server time), to everyone
// who has the "monthly_recap" event on and a channel set up. A server that was off then catches up.
func (s *Server) sendMonthlyRecaps(ctx context.Context) {
	t := time.Now()
	if !recapDue(t) {
		return
	}
	month := t.AddDate(0, -1, 0).Format("2006-01")
	st, err := s.db.Settings(ctx)
	if err != nil || st["recap_sent"] == month {
		return
	}
	if err := s.db.SetSettings(ctx, map[string]string{"recap_sent": month}); err != nil {
		return
	}
	users, err := s.db.NotifyUsers(ctx)
	if err != nil {
		return
	}
	for uid, raw := range users {
		if !parsePrefs(raw).Events["monthly_recap"] {
			continue
		}
		u, err := s.db.UserByID(ctx, uid)
		if err != nil {
			continue
		}
		loc := userLocation(u)
		start := time.Date(t.Year(), t.Month()-1, 1, 0, 0, 0, 0, loc)
		end := start.AddDate(0, 1, 0)
		ins, err := s.computeInsights(ctx, uid, start.UnixMilli(), end.UnixMilli()-1, loc, true)
		if err != nil {
			slog.Warn("monthly recap", "user", uid, "err", err)
			continue
		}
		if ins.DaysTracked == 0 {
			continue
		}
		var prefs struct{ Units string }
		json.Unmarshal(u.Prefs, &prefs)
		title, body := recapText(start, ins, s.cfg.BaseURL, prefs.Units == "imperial")
		s.notifyUser(uid, "monthly_recap", title, body)
	}
}

// recapDue: from 08:00 on the 1st, and for a week after in case the server was off.
func recapDue(t time.Time) bool { return t.Day() <= 7 && (t.Day() > 1 || t.Hour() >= 8) }

// plural writes a count with its noun: "1 place", "3 places".
func plural(n int, one, many string) string {
	if n == 1 {
		return "1 " + one
	}
	return strconv.Itoa(n) + " " + many
}

// tripModeText completes "Longest trip: 12.3 km by …".
var tripModeText = map[string]string{"walk": " on foot", "cycle": " by bike", "drive": " by car", "train": " by train", "flight": " by plane"}

func recapText(month time.Time, ins *insightsOut, baseURL string, imperial bool) (string, string) {
	unit, per := "km", 1000.0
	if imperial {
		unit, per = "mi", 1609.344
	}
	var b strings.Builder
	fmt.Fprintf(&b, "%s: %.0f %s travelled, %s, %s tracked.\n", month.Format("January 2006"), ins.Distance/per, unit,
		plural(ins.Places, "place", "places"), plural(ins.DaysTracked, "day", "days"))
	if len(ins.TopPlaces) > 0 {
		names := []string{}
		for _, p := range ins.TopPlaces[:min(3, len(ins.TopPlaces))] {
			if p.Name != "" {
				names = append(names, p.Name)
			}
		}
		if len(names) > 0 {
			fmt.Fprintf(&b, "Most time at: %s.\n", strings.Join(names, ", "))
		}
	}
	if ins.New != nil && len(ins.New.Places)+len(ins.New.Cities) > 0 {
		fmt.Fprintf(&b, "New this month: %s, %s.\n", plural(len(ins.New.Places), "place", "places"), plural(len(ins.New.Cities), "city", "cities"))
	}
	if ins.LongestTrip != nil {
		fmt.Fprintf(&b, "Longest trip: %.1f %s%s.\n", ins.LongestTrip.Distance/per, unit, tripModeText[ins.LongestTrip.Mode])
	}
	if baseURL != "" {
		fmt.Fprintf(&b, "\nSee your recap: %s/insights/recap/%s", strings.TrimRight(baseURL, "/"), month.Format("2006-01"))
	}
	return "Your " + month.Format("January") + " in places", b.String()
}

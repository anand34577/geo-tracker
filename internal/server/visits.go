package server

import (
	"errors"
	"net/http"
	"strconv"
	"time"

	"geotracker/internal/geo"
	"geotracker/internal/store"
	"geotracker/internal/timeline"
)

// ── Visits added by hand ─────────────────────────────────────

const (
	maxManualVisit  = 7 * 24 * time.Hour
	manualPointStep = int64(15 * time.Minute / time.Millisecond)
)

// addVisit records a visit the phone missed. It is stored as location points, so the timeline,
// insights, places and exports treat it like any other visit.
func (s *Server) addVisit(w http.ResponseWriter, r *http.Request, u *store.User) {
	var req struct {
		Start int64   `json:"start"`
		End   int64   `json:"end"`
		Lat   float64 `json:"lat"`
		Lon   float64 `json:"lon"`
	}
	if !decode(w, r, &req) {
		return
	}
	ctx := r.Context()
	at := func(ts int64) geo.Point { return geo.Point{TS: ts, Lat: req.Lat, Lon: req.Lon, Accuracy: geo.F(10)} }
	switch {
	case !at(req.Start).Valid():
		fail(w, http.StatusBadRequest, "choose a place and a start time")
		return
	case req.End > time.Now().UnixMilli():
		fail(w, http.StatusBadRequest, "the visit must be in the past")
		return
	case req.End-req.Start < timeline.Default.StayMinMs:
		fail(w, http.StatusBadRequest, "a visit must last at least 5 minutes")
		return
	case req.End-req.Start > maxManualVisit.Milliseconds():
		fail(w, http.StatusBadRequest, "a visit can last up to 7 days")
		return
	}
	n, err := s.db.CountPoints(ctx, u.ID, req.Start, req.End, 0)
	if err != nil {
		internal(w, r, err)
		return
	}
	if n > 0 {
		fail(w, http.StatusConflict, "your phone recorded locations in that time; choose a time without any")
		return
	}
	// Rebuilds start at the oldest raw point. Going further back than that would replace visits
	// whose points retention has deleted, and they can't be recreated.
	if lost, err := s.db.HasVisitsWithoutPoints(ctx, u.ID, req.Start); err != nil {
		internal(w, r, err)
		return
	} else if lost {
		fail(w, http.StatusConflict, "that part of your history can no longer be changed: its recorded points were deleted by your retention setting")
		return
	}
	pts := []geo.Point{}
	for ts := req.Start; ts < req.End; ts += manualPointStep {
		pts = append(pts, at(ts))
	}
	pts = append(pts, at(req.End))
	if err := s.db.AddManualVisit(ctx, u.ID, req.Start, req.End, pts); err != nil {
		internal(w, r, err)
		return
	}
	s.wake(s.wakeTimeline)
	writeJSON(w, http.StatusCreated, map[string]int64{"start": req.Start, "end": req.End})
}

// removeManualVisit deletes a visit added by hand together with its points.
func (s *Server) removeManualVisit(w http.ResponseWriter, r *http.Request, u *store.User) {
	start, _ := strconv.ParseInt(r.PathValue("start"), 10, 64)
	if err := s.db.RemoveManualVisit(r.Context(), u.ID, start); errors.Is(err, store.ErrNotFound) {
		fail(w, http.StatusNotFound, "no visit was added by hand at that time")
		return
	} else if err != nil {
		internal(w, r, err)
		return
	}
	s.wake(s.wakeTimeline)
	w.WriteHeader(http.StatusNoContent)
}

package store

import (
	"context"
	"database/sql"
	"slices"

	"geotracker/internal/geo"
)

// ── Visit corrections ────────────────────────────────────────

// VisitEdit is the user's correction of one detected visit (see migration 0009).
type VisitEdit struct {
	Start   int64  `json:"start"`
	Name    string `json:"name"`
	PlaceID int64  `json:"place_id"` // 0 = automatic
	NoPlace bool   `json:"no_place"`
	Hidden  bool   `json:"hidden"`
	MergeTo int64  `json:"merge_to"`
	Note    string `json:"note"`
	EndAt   int64  `json:"end_at"` // added by hand: when it ended (0 = a detected visit)
}

func (e VisitEdit) empty() bool {
	return e.Name == "" && e.PlaceID == 0 && !e.NoPlace && !e.Hidden && e.MergeTo == 0 && e.Note == "" && e.EndAt == 0
}

// visitSlack matches an edit to a recomputed visit starting within 2 minutes of it.
const visitSlack = 120_000

// visitEditCols and scanVisitEdit keep the queries below in step.
const visitEditCols = `start_ts, name, COALESCE(place_id, 0), no_place, hidden, merge_to, note, end_at`

func scanVisitEdit(row scanner) (e VisitEdit, err error) {
	err = row.Scan(&e.Start, &e.Name, &e.PlaceID, &e.NoPlace, &e.Hidden, &e.MergeTo, &e.Note, &e.EndAt)
	return
}

// VisitEditAt returns the edit for the visit starting near `start` (zero value if none).
func (s *Store) VisitEditAt(ctx context.Context, userID, start int64) (VisitEdit, error) {
	e, err := scanVisitEdit(s.R.QueryRowContext(ctx, `SELECT `+visitEditCols+` FROM visit_edits
		WHERE user_id = ? AND start_ts BETWEEN ? AND ? ORDER BY ABS(start_ts - ?) LIMIT 1`,
		userID, start-visitSlack, start+visitSlack, start))
	if err == sql.ErrNoRows {
		return VisitEdit{Start: start}, nil
	}
	return e, err
}

// SaveVisitEdit stores a correction; an edit that changes nothing is removed.
func (s *Store) SaveVisitEdit(ctx context.Context, userID int64, e VisitEdit) error {
	tx, err := s.W.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, `DELETE FROM visit_edits WHERE user_id = ? AND start_ts BETWEEN ? AND ?`, userID, e.Start-visitSlack, e.Start+visitSlack); err != nil {
		return err
	}
	if !e.empty() {
		if _, err := tx.ExecContext(ctx, `INSERT INTO visit_edits (user_id, start_ts, name, place_id, no_place, hidden, merge_to, note, end_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`,
			userID, e.Start, e.Name, nullID(e.PlaceID), e.NoPlace, e.Hidden, e.MergeTo, e.Note, e.EndAt); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// applyVisitEdits applies the user's corrections to visits (sorted by start) and drops the
// trips a merge swallowed. ponytail: a merge is only seen when its first visit is in the
// queried range; merges spanning a range boundary show unmerged on the far side.
func (s *Store) applyVisitEdits(ctx context.Context, userID int64, visits []VisitRow, trips []TripRow) ([]VisitRow, []TripRow, error) {
	if len(visits) == 0 {
		return visits, trips, nil
	}
	rows, err := s.R.QueryContext(ctx, `SELECT `+visitEditCols+` FROM visit_edits WHERE user_id = ? AND start_ts BETWEEN ? AND ?`,
		userID, visits[0].Start-visitSlack, visits[len(visits)-1].Start+visitSlack)
	if err != nil {
		return nil, nil, err
	}
	var edits []VisitEdit
	for rows.Next() {
		e, err := scanVisitEdit(rows)
		if err != nil {
			rows.Close()
			return nil, nil, err
		}
		edits = append(edits, e)
	}
	rows.Close()
	if err := rows.Err(); err != nil || len(edits) == 0 {
		return visits, trips, err
	}

	var swallowed [][2]int64 // [from, to] spans absorbed by merges
	out := visits[:0:0]
	for _, v := range visits {
		if n := len(swallowed); n > 0 && v.Start > swallowed[n-1][0] && v.Start <= swallowed[n-1][1] {
			continue // absorbed by the merged visit before it
		}
		for _, e := range edits {
			if d := v.Start - e.Start; d < -visitSlack || d > visitSlack {
				continue
			}
			v.Manual = e.EndAt > 0
			v.Edited = e.Name != "" || e.PlaceID != 0 || e.NoPlace || e.MergeTo != 0
			v.Note = e.Note
			if e.EndAt > v.Start {
				v.End = min(v.End, e.EndAt)
			}
			v.CustomName, v.PinnedPlace, v.NoPlace = e.Name, e.PlaceID, e.NoPlace
			if e.Hidden {
				v.Hidden = true
			}
			if e.MergeTo > v.End {
				swallowed = append(swallowed, [2]int64{v.End, e.MergeTo})
				v.MergedTo, v.End = e.MergeTo, e.MergeTo
			}
		}
		if !v.Hidden {
			out = append(out, v)
		}
	}
	trips = slices.DeleteFunc(trips, func(t TripRow) bool {
		for _, sw := range swallowed {
			if t.Start >= sw[0] && t.Start < sw[1] {
				return true
			}
		}
		return false
	})
	return out, trips, nil
}

// RemovedVisits returns the visits overlapping [from, to] that the user deleted from the timeline.
func (s *Store) RemovedVisits(ctx context.Context, userID, from, to int64) ([]VisitRow, error) {
	rows, err := s.R.QueryContext(ctx, `SELECT v.start_ts, v.end_ts, v.lat, v.lon, COALESCE(NULLIF(e.name, ''), g.name, ''), COALESCE(e.place_id, 0), e.no_place
		FROM visit_edits e
		JOIN visits v ON v.user_id = e.user_id AND v.start_ts BETWEEN e.start_ts - ? AND e.start_ts + ?
		LEFT JOIN geocode_cache g ON g.id = v.geocode_id
		WHERE e.user_id = ? AND e.hidden = 1 AND v.end_ts >= ? AND v.start_ts <= ? ORDER BY v.start_ts`,
		visitSlack, visitSlack, userID, from, to)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []VisitRow
	for rows.Next() {
		var v VisitRow
		if err := rows.Scan(&v.Start, &v.End, &v.Lat, &v.Lon, &v.Name, &v.PinnedPlace, &v.NoPlace); err != nil {
			return nil, err
		}
		out = append(out, v)
	}
	return out, rows.Err()
}

// ── Visits added by hand ─────────────────────────────────────

// HasVisitsWithoutPoints reports whether raw points no longer reach back to the visits after
// ts: retention deletes points but keeps the visits made from them.
func (s *Store) HasVisitsWithoutPoints(ctx context.Context, userID, ts int64) (found bool, err error) {
	err = s.R.QueryRowContext(ctx, `SELECT EXISTS (SELECT 1 FROM visits WHERE user_id = ? AND end_ts >= ? AND NOT `+visitRebuildable+`)`, userID, ts).Scan(&found)
	return
}

// AddManualVisit stores the points of a visit added by hand and the end the user gave it.
func (s *Store) AddManualVisit(ctx context.Context, userID, start, end int64, pts []geo.Point) error {
	if err := s.SaveVisitEdit(ctx, userID, VisitEdit{Start: start, EndAt: end}); err != nil {
		return err
	}
	_, err := s.InsertPoints(ctx, userID, 0, 0, pts)
	return err
}

// RemoveManualVisit deletes a visit added by hand with its points. Fixes a phone uploaded
// late for the same time are somewhere else (or have a device) and stay.
func (s *Store) RemoveManualVisit(ctx context.Context, userID, start int64) error {
	e, err := s.VisitEditAt(ctx, userID, start)
	if err != nil {
		return err
	}
	if e.EndAt == 0 {
		return ErrNotFound
	}
	tx, err := s.W.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if _, err := dropRebuildable(ctx, tx, userID, e.Start, e.EndAt); err != nil {
		return err
	}
	// Its points may already be gone (retention): then the visit itself is all there is.
	if _, err := tx.ExecContext(ctx, `DELETE FROM visits WHERE user_id = ? AND start_ts = ?`, userID, e.Start); err != nil {
		return err
	}
	const mine = `user_id = ?1 AND device_id IS NULL AND ts BETWEEN ?2 AND ?3
		AND (lat, lon) = (SELECT lat, lon FROM points WHERE user_id = ?1 AND ts = ?2)`
	if err := noteDeleted(ctx, tx, mine, userID, e.Start, e.EndAt); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM points WHERE `+mine, userID, e.Start, e.EndAt); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM visit_edits WHERE user_id = ? AND start_ts = ?`, userID, e.Start); err != nil {
		return err
	}
	if err := markDirty(ctx, tx, userID, beforeDeleted(e.Start)); err != nil {
		return err
	}
	return tx.Commit()
}

// ── Corrections in the archive ───────────────────────────────

// TripEdit is the user's correction of one trip's transport mode.
type TripEdit struct {
	Start int64
	Mode  string
}

// Corrections returns everything the user changed by hand on their timeline.
func (s *Store) Corrections(ctx context.Context, userID int64) ([]VisitEdit, []TripEdit, error) {
	rows, err := s.R.QueryContext(ctx, `SELECT `+visitEditCols+` FROM visit_edits WHERE user_id = ? ORDER BY start_ts`, userID)
	if err != nil {
		return nil, nil, err
	}
	defer rows.Close()
	var visits []VisitEdit
	for rows.Next() {
		e, err := scanVisitEdit(rows)
		if err != nil {
			return nil, nil, err
		}
		visits = append(visits, e)
	}
	if err := rows.Err(); err != nil {
		return nil, nil, err
	}
	trows, err := s.R.QueryContext(ctx, `SELECT start_ts, mode FROM trip_modes WHERE user_id = ? ORDER BY start_ts`, userID)
	if err != nil {
		return nil, nil, err
	}
	defer trows.Close()
	var trips []TripEdit
	for trows.Next() {
		var e TripEdit
		if err := trows.Scan(&e.Start, &e.Mode); err != nil {
			return nil, nil, err
		}
		trips = append(trips, e)
	}
	return visits, trips, trows.Err()
}

// AddCorrections restores corrections from an archive. Ones made here since then win.
func (s *Store) AddCorrections(ctx context.Context, userID int64, visits []VisitEdit, trips []TripEdit) error {
	tx, err := s.W.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, e := range visits {
		if e.empty() {
			continue
		}
		if _, err := tx.ExecContext(ctx, `INSERT INTO visit_edits (user_id, start_ts, name, place_id, no_place, hidden, merge_to, note, end_at)
			SELECT ?, ?, ?, ?, ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM visit_edits WHERE user_id = ? AND start_ts BETWEEN ? AND ?)`,
			userID, e.Start, e.Name, nullID(e.PlaceID), e.NoPlace, e.Hidden, e.MergeTo, e.Note, e.EndAt, userID, e.Start-visitSlack, e.Start+visitSlack); err != nil {
			return err
		}
	}
	for _, e := range trips {
		if _, err := tx.ExecContext(ctx, `INSERT INTO trip_modes (user_id, start_ts, mode)
			SELECT ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM trip_modes WHERE user_id = ? AND start_ts BETWEEN ? AND ?)`,
			userID, e.Start, e.Mode, userID, e.Start-visitSlack, e.Start+visitSlack); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// ── Device health ────────────────────────────────────────────

type DeviceFix struct {
	TS      int64
	Lat     float64
	Lon     float64
	Battery *int
}

// DeviceFixes returns one device's fixes in [from, to], oldest first.
func (s *Store) DeviceFixes(ctx context.Context, userID, deviceID, from, to int64) ([]DeviceFix, error) {
	rows, err := s.R.QueryContext(ctx, `SELECT ts, lat, lon, battery FROM points WHERE device_id = ? AND user_id = ? AND ts BETWEEN ? AND ? ORDER BY ts`,
		deviceID, userID, from, to)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []DeviceFix
	for rows.Next() {
		var f DeviceFix
		if err := rows.Scan(&f.TS, &f.Lat, &f.Lon, &f.Battery); err != nil {
			return nil, err
		}
		out = append(out, f)
	}
	return out, rows.Err()
}

// LastFixBefore is the device's latest fix before ts, to tell whether a range starts mid-gap.
func (s *Store) LastFixBefore(ctx context.Context, userID, deviceID, ts int64) (*DeviceFix, error) {
	var f DeviceFix
	err := s.R.QueryRowContext(ctx, `SELECT ts, lat, lon, battery FROM points WHERE device_id = ? AND user_id = ? AND ts < ? ORDER BY ts DESC LIMIT 1`,
		deviceID, userID, ts).Scan(&f.TS, &f.Lat, &f.Lon, &f.Battery)
	if err == sql.ErrNoRows {
		return nil, nil
	}
	return &f, err
}

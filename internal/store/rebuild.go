package store

import (
	"context"
	"database/sql"
	"slices"

	"geotracker/internal/geo"
	"geotracker/internal/timeline"
)

// ── Rebuilding visits and trips from raw points ──────────────
//
// Retention deletes raw points but keeps the visits and trips made from them. Those can't be
// recreated, so a rebuild may only replace what it can compute again. Every visit starts and
// every trip ends at a recorded point, which is how the two are told apart.

const (
	// visitRebuildable: the point the visit starts at is still there.
	visitRebuildable = `EXISTS (SELECT 1 FROM points p WHERE p.user_id = visits.user_id AND p.ts = visits.start_ts)`
	// tripRebuildable: the end point and one at or shortly before the start are still there. A trip
	// starts when the visit before it ended, which can be up to 48 h after that visit's last point.
	tripRebuildable = `EXISTS (SELECT 1 FROM points p WHERE p.user_id = trips.user_id AND p.ts = trips.end_ts)
		AND EXISTS (SELECT 1 FROM points p WHERE p.user_id = trips.user_id AND p.ts BETWEEN trips.start_ts - 172800000 AND trips.start_ts)`
)

type span struct {
	id         int64
	start, end int64
	lat, lon   float64
}

// overlapping returns the index of the first span (sorted, not overlapping each other) that
// shares time with [start, end), or -1.
func overlapping(spans []span, start, end int64) int {
	i, _ := slices.BinarySearchFunc(spans, start, func(s span, t int64) int {
		if s.end <= t {
			return -1
		}
		return 1
	})
	if i < len(spans) && spans[i].start < end {
		return i
	}
	return -1
}

// RebuildTimeline replaces the visits and trips from `from` onward with newly computed ones, in
// one transaction. Visits and trips whose raw points are gone stay; computed ones never overlap them.
func (s *Store) RebuildTimeline(ctx context.Context, userID, from int64, visits []timeline.Visit, trips []timeline.Trip) error {
	tx, err := s.W.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, `DELETE FROM visits WHERE user_id = ? AND start_ts >= ? AND `+visitRebuildable, userID, from); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM trips WHERE user_id = ? AND start_ts >= ? AND `+tripRebuildable, userID, from); err != nil {
		return err
	}
	keptV, err := spansFrom(ctx, tx, `SELECT id, start_ts, end_ts, lat, lon FROM visits WHERE user_id = ? AND end_ts > ? ORDER BY start_ts`, userID, from)
	if err != nil {
		return err
	}
	keptT, err := spansFrom(ctx, tx, `SELECT id, start_ts, end_ts, 0, 0 FROM trips WHERE user_id = ? AND end_ts > ? ORDER BY start_ts`, userID, from)
	if err != nil {
		return err
	}

	// The points were read before this transaction: one deleted since must not come back as a visit.
	vs, err := tx.PrepareContext(ctx, `INSERT INTO visits (user_id, start_ts, end_ts, lat, lon, radius_m, points)
		SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7 WHERE EXISTS (SELECT 1 FROM points WHERE user_id = ?1 AND ts = ?2)`)
	if err != nil {
		return err
	}
	defer vs.Close()
	for _, v := range visits {
		if i := overlapping(keptV, v.Start, v.End); i >= 0 {
			// The rest of a stay whose first points are gone: the kept visit may have to last longer.
			k := &keptV[i]
			end := v.End
			if i+1 < len(keptV) {
				end = min(end, keptV[i+1].start)
			}
			if v.Start >= k.start && end > k.end && geo.Distance(k.lat, k.lon, v.Lat, v.Lon) <= 2*timeline.Default.StayRadius {
				if _, err := tx.ExecContext(ctx, `UPDATE visits SET end_ts = ? WHERE id = ?`, end, k.id); err != nil {
					return err
				}
				k.end = end
			}
			continue
		}
		if overlapping(keptT, v.Start, v.End) >= 0 {
			continue
		}
		if _, err := vs.ExecContext(ctx, userID, v.Start, v.End, v.Lat, v.Lon, v.Radius, v.Points); err != nil {
			return err
		}
	}

	ts, err := tx.PrepareContext(ctx, `INSERT INTO trips (user_id, start_ts, end_ts, distance_m, mode, confidence)
		SELECT ?1, ?2, ?3, ?4, ?5, ?6 WHERE EXISTS (SELECT 1 FROM points WHERE user_id = ?1 AND ts = ?3)`)
	if err != nil {
		return err
	}
	defer ts.Close()
	for _, t := range trips {
		// A few minutes left of a cut-off stay look like the start of the trip after it.
		if i := overlapping(keptV, t.Start, t.End); i >= 0 && t.Start >= keptV[i].start && t.End > keptV[i].end {
			t.Start = keptV[i].end
		}
		if overlapping(keptV, t.Start, t.End) >= 0 || overlapping(keptT, t.Start, t.End) >= 0 {
			continue
		}
		if _, err := ts.ExecContext(ctx, userID, t.Start, t.End, t.Distance, t.Mode, t.Confidence); err != nil {
			return err
		}
	}
	return tx.Commit()
}

func spansFrom(ctx context.Context, tx *sql.Tx, q string, userID, from int64) ([]span, error) {
	rows, err := tx.QueryContext(ctx, q, userID, from)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []span
	for rows.Next() {
		var s span
		if err := rows.Scan(&s.id, &s.start, &s.end, &s.lat, &s.lon); err != nil {
			return nil, err
		}
		out = append(out, s)
	}
	return out, rows.Err()
}

// dropRebuildable removes the visits and trips in [from, to] that the next rebuild computes again.
// Call it before deleting their points: afterwards they would look like kept history.
func dropRebuildable(ctx context.Context, tx *sql.Tx, userID, from, to int64) (int64, error) {
	res, err := tx.ExecContext(ctx, `DELETE FROM visits WHERE user_id = ? AND start_ts BETWEEN ? AND ? AND `+visitRebuildable, userID, from, to)
	if err != nil {
		return 0, err
	}
	n, _ := res.RowsAffected()
	_, err = tx.ExecContext(ctx, `DELETE FROM trips WHERE user_id = ? AND start_ts <= ? AND end_ts >= ? AND `+tripRebuildable, userID, to, from)
	return n, err
}

// noteDeleted records the period of the points that match `where`, which are about to be deleted, for
// phones that keep a copy. Retention doesn't: it saves space here and is no wish to erase history.
func noteDeleted(ctx context.Context, tx *sql.Tx, where string, args ...any) error {
	_, err := tx.ExecContext(ctx, `INSERT INTO deleted_periods (user_id, from_ts, to_ts)
		SELECT user_id, MIN(ts), MAX(ts) FROM points WHERE `+where+` GROUP BY user_id`, args...)
	return err
}

// DeletedPeriod is a time span in which points were deleted by hand (others in it may remain).
type DeletedPeriod struct {
	ID   int64 `json:"id"`
	From int64 `json:"from"`
	To   int64 `json:"to"`
}

// DeletedPeriods lists the deletions after the given id, oldest first.
func (s *Store) DeletedPeriods(ctx context.Context, userID, after int64) ([]DeletedPeriod, error) {
	rows, err := s.R.QueryContext(ctx, `SELECT id, from_ts, to_ts FROM deleted_periods WHERE user_id = ? AND id > ? ORDER BY id LIMIT 1000`, userID, after)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []DeletedPeriod{}
	for rows.Next() {
		var d DeletedPeriod
		if err := rows.Scan(&d.ID, &d.From, &d.To); err != nil {
			return nil, err
		}
		out = append(out, d)
	}
	return out, rows.Err()
}

// DeletePoints deletes everything recorded in [from, to]: raw points, the visits and trips there
// (also those whose points retention already removed), and the notes and corrections on them.
func (s *Store) DeletePoints(ctx context.Context, userID, from, to int64) (points, visits int64, err error) {
	tx, err := s.W.BeginTx(ctx, nil)
	if err != nil {
		return 0, 0, err
	}
	defer tx.Rollback()
	if visits, err = dropRebuildable(ctx, tx, userID, from, to); err != nil {
		return 0, 0, err
	}
	// Kept visits (no points) that reach beyond the range keep the part outside it. The part after
	// the range is added first, while the original end is still known.
	const kept = ` AND NOT ` + visitRebuildable
	for _, q := range []string{
		`INSERT INTO visits (user_id, start_ts, end_ts, lat, lon, radius_m, points, geocode_id)
			SELECT user_id, ?3 + 1, end_ts, lat, lon, radius_m, points, geocode_id FROM visits
			WHERE user_id = ?1 AND start_ts <= ?3 AND end_ts > ?3 + 1 AND end_ts >= ?2` + kept,
		`UPDATE visits SET end_ts = ?2 - 1 WHERE user_id = ?1 AND start_ts < ?2 - 1 AND end_ts >= ?2 AND ?3 >= ?2` + kept,
		`DELETE FROM trips WHERE user_id = ?1 AND start_ts <= ?3 AND end_ts >= ?2 AND NOT (` + tripRebuildable + `)`,
		`DELETE FROM visit_edits WHERE user_id = ?1 AND start_ts BETWEEN ?2 AND ?3`,
		`DELETE FROM trip_modes WHERE user_id = ?1 AND start_ts BETWEEN ?2 AND ?3`,
	} {
		if _, err := tx.ExecContext(ctx, q, userID, from, to); err != nil {
			return 0, 0, err
		}
	}
	res, err := tx.ExecContext(ctx, `DELETE FROM visits WHERE user_id = ? AND start_ts BETWEEN ? AND ?`, userID, from, to)
	if err != nil {
		return 0, 0, err
	}
	n, _ := res.RowsAffected()
	visits += n
	if err := noteDeleted(ctx, tx, `user_id = ? AND ts BETWEEN ? AND ?`, userID, from, to); err != nil {
		return 0, 0, err
	}
	if res, err = tx.ExecContext(ctx, `DELETE FROM points WHERE user_id = ? AND ts BETWEEN ? AND ?`, userID, from, to); err != nil {
		return 0, 0, err
	}
	if points, _ = res.RowsAffected(); points > 0 {
		if err := markDirty(ctx, tx, userID, beforeDeleted(from)); err != nil {
			return 0, 0, err
		}
	}
	return points, visits, tx.Commit()
}

package server

import (
	"context"
	"slices"

	"geotracker/internal/geo"
	"geotracker/internal/store"
	"geotracker/internal/transfer"
)

// samePlace finds the saved place an archive's place refers to: same name, same spot.
func samePlace(places []store.Place, p transfer.Place) *store.Place {
	for i, e := range places {
		if e.Name == p.Name && geo.Distance(e.Lat, e.Lon, p.Lat, p.Lon) < 5 {
			return &places[i]
		}
	}
	return nil
}

// exportCorrections collects the user's visit and trip corrections in [from, to] for the archive.
func (s *Server) exportCorrections(ctx context.Context, userID, from, to int64, places []store.Place) (transfer.Corrections, error) {
	out := transfer.Corrections{Visits: []transfer.VisitFix{}, Trips: []transfer.TripFix{}}
	visits, trips, err := s.db.Corrections(ctx, userID)
	if err != nil {
		return out, err
	}
	for _, e := range visits {
		if e.Start < from || e.Start > to {
			continue
		}
		f := transfer.VisitFix{Start: e.Start, Name: e.Name, NoPlace: e.NoPlace, Hidden: e.Hidden, MergeTo: e.MergeTo, Note: e.Note, EndAt: e.EndAt}
		for _, p := range places {
			if p.ID == e.PlaceID {
				f.Place = &transfer.Place{Name: p.Name, Icon: p.Icon, Lat: p.Lat, Lon: p.Lon, Radius: p.Radius, Private: p.Private}
			}
		}
		out.Visits = append(out.Visits, f)
	}
	for _, e := range trips {
		if e.Start >= from && e.Start <= to {
			out.Trips = append(out.Trips, transfer.TripFix(e))
		}
	}
	return out, nil
}

// importCorrections reapplies an archive's corrections. The file is untrusted, so it gets the
// same checks as the API.
func (s *Server) importCorrections(ctx context.Context, userID int64, c transfer.Corrections, places []store.Place) error {
	var visits []store.VisitEdit
	for _, f := range c.Visits {
		if f.Start <= 0 || tooLong(f.Name, 80) || (f.MergeTo != 0 && f.MergeTo <= f.Start) ||
			tooLong(f.Note, maxNote) || (f.EndAt != 0 && f.EndAt <= f.Start) {
			continue
		}
		e := store.VisitEdit{Start: f.Start, Name: f.Name, NoPlace: f.NoPlace, Hidden: f.Hidden, MergeTo: f.MergeTo, Note: f.Note, EndAt: f.EndAt}
		if f.Place != nil {
			if p := samePlace(places, *f.Place); p != nil {
				e.PlaceID = p.ID
			}
		}
		visits = append(visits, e)
	}
	var trips []store.TripEdit
	for _, f := range c.Trips {
		if f.Start > 0 && slices.Contains(tripModes, f.Mode) {
			trips = append(trips, store.TripEdit(f))
		}
	}
	return s.db.AddCorrections(ctx, userID, visits, trips)
}

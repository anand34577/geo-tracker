package geocode

import (
	"context"
	"net/http"
	"net/http/httptest"
	"testing"
)

func serve(t *testing.T, body string) (*Client, string) {
	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.Write([]byte(body)) }))
	t.Cleanup(ts.Close)
	return &Client{HTTP: ts.Client(), UserAgent: "test"}, ts.URL
}

// The shape photon.komoot.io really answers with: osm_id is a number, extent a list.
func TestPhotonReverse(t *testing.T) {
	c, url := serve(t, `{"type":"FeatureCollection","features":[{"type":"Feature","properties":{"osm_type":"W","osm_id":38862723,
		"osm_key":"tourism","type":"house","postcode":"10557","countrycode":"DE","name":"Reichstag","country":"Germany","city":"Berlin",
		"street":"Platz der Republik","housenumber":"1","extent":[13.37,52.51,13.38,52.52]},"geometry":{"type":"Point","coordinates":[13.37,52.51]}}]}`)
	r, err := c.Reverse(context.Background(), "photon", url, 52.51, 13.37)
	if err != nil {
		t.Fatal(err)
	}
	if want := (Result{"Reichstag", "Platz der Republik 1, Berlin", "Berlin", "DE"}); *r != want {
		t.Errorf("got %+v", *r)
	}
	c, url = serve(t, `{"features":[]}`)
	if r, err := c.Reverse(context.Background(), "photon", url, 0, -30); err != nil || *r != (Result{}) {
		t.Errorf("ocean: %+v %v", r, err)
	}
}

func TestNominatimReverse(t *testing.T) {
	c, url := serve(t, `{"place_id":1,"lat":"52.5","name":"","address":{"road":"Main St","house_number":"5","town":"Springfield","country_code":"us"}}`)
	r, err := c.Reverse(context.Background(), "nominatim", url, 1, 2)
	if err != nil || *r != (Result{"Main St 5", "Main St 5, Springfield", "Springfield", "US"}) {
		t.Errorf("%+v %v", r, err)
	}
}

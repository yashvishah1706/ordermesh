package main

import "testing"

func TestPercentile(t *testing.T) {
	v := []float64{1, 2, 3, 4, 5, 6, 7, 8, 9, 10}
	for _, c := range []struct{ p int; want float64 }{{50, 5}, {95, 10}, {90, 9}, {0, 1}} {
		if got := percentile(v, c.p); got != c.want {
			t.Errorf("p%d = %v, want %v", c.p, got, c.want)
		}
	}
	if percentile(nil, 95) != 0 {
		t.Error("empty input")
	}
}

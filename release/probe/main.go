// ordermesh-probe sends order requests and reports errors and latency as JSON.
package main

import (
	"bytes"
	"crypto/rand"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"net/http"
	"os"
	"runtime"
	"sort"
	"sync"
	"time"
)

type result struct {
	Arch     string  `json:"arch"`
	Requests int     `json:"requests"`
	Errors   int     `json:"errors"`
	P50      float64 `json:"p50_ms"`
	P95      float64 `json:"p95_ms"`
	Rate     float64 `json:"requests_per_s"`
}

// percentile uses the nearest-rank method on an already sorted slice.
func percentile(sorted []float64, p int) float64 {
	if len(sorted) == 0 {
		return 0
	}
	rank := (p*len(sorted) + 99) / 100
	return sorted[max(rank, 1)-1]
}

func main() {
	url := flag.String("url", "http://127.0.0.1:8081/api/orders", "order endpoint")
	n := flag.Int("n", 200, "requests to send")
	c := flag.Int("c", 8, "requests in flight")
	flag.Parse()

	run := make([]byte, 6)
	if _, err := rand.Read(run); err != nil {
		panic(err)
	}
	client := &http.Client{Timeout: 5 * time.Second}
	jobs := make(chan int)
	var mu sync.Mutex
	var times []float64
	errors := 0
	var wg sync.WaitGroup
	start := time.Now()
	for w := 0; w < *c; w++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for i := range jobs {
				body := fmt.Sprintf(`{"requestKey":"probe-%x-%d","customerId":"probe","productId":"SKU-1","quantity":1,"totalAmount":10}`, run, i)
				t := time.Now()
				res, err := client.Post(*url, "application/json", bytes.NewBufferString(body))
				ms := float64(time.Since(t).Microseconds()) / 1000
				ok := err == nil && res.StatusCode == http.StatusCreated
				if err == nil {
					io.Copy(io.Discard, res.Body)
					res.Body.Close()
				}
				mu.Lock()
				times = append(times, ms)
				if !ok {
					errors++
				}
				mu.Unlock()
			}
		}()
	}
	for i := 0; i < *n; i++ {
		jobs <- i
	}
	close(jobs)
	wg.Wait()
	sort.Float64s(times)
	json.NewEncoder(os.Stdout).Encode(result{runtime.GOARCH, *n, errors, percentile(times, 50), percentile(times, 95),
		float64(*n) / time.Since(start).Seconds()})
}

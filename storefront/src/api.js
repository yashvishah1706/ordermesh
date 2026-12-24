async function call(url, options) {
  const res = await fetch(url, options);
  const body = await res.json().catch(() => ({}));
  if (!res.ok) throw Object.assign(new Error(body.error || `Request failed (${res.status})`), { status: res.status });
  return body;
}
export const products = (q, category) => call(`/api/products?${new URLSearchParams({ q, category })}`);
export const checkout = (key, customerId, items) => call('/api/checkouts', {
  method: 'POST',
  headers: { 'Content-Type': 'application/json', 'Idempotency-Key': key },
  body: JSON.stringify({ customerId, items }),
});
export const getCheckout = (id) => call(`/api/checkouts/${encodeURIComponent(id)}`);

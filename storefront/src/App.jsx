import { useEffect, useRef, useState } from 'react';
import * as api from './api.js';

const money = (n) => `$${Number(n).toFixed(2)}`;
const WORDS = {
  WAITING: 'Sending your order', PENDING: 'Taking payment', CONFIRMED: 'Paid',
  INVENTORY_RESERVED: 'Packed and ready to ship', PAYMENT_FAILED: 'Payment failed', UNKNOWN: 'Checking',
};
const done = (s) => s === 'INVENTORY_RESERVED' || s === 'PAYMENT_FAILED';

export default function App({ pollMs = 1000 }) {
  const [list, setList] = useState([]);
  const [q, setQ] = useState('');
  const [category, setCategory] = useState('');
  const [cart, setCart] = useState({});
  const [name, setName] = useState('');
  const [order, setOrder] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [refresh, setRefresh] = useState(0);
  // One key per cart: pressing "Place order" again after a lost reply cannot buy twice.
  const key = useRef(null);

  useEffect(() => {
    let latest = true;
    api.products(q, category).then((p) => latest && setList(p)).catch((e) => latest && setError(e.message));
    return () => { latest = false; };
  }, [q, category, refresh]);

  useEffect(() => {
    if (!order || order.lines.every((l) => done(l.status))) return undefined;
    const t = setTimeout(() => {
      api.getCheckout(order.id).then(setOrder).catch(() => setOrder({ ...order }));
    }, pollMs);
    return () => clearTimeout(t);
  }, [order, pollMs]);

  function change(product, by) {
    key.current = null;
    setError('');
    setCart((c) => {
      const qty = Math.max(0, Math.min(20, (c[product.id]?.qty || 0) + by));
      const next = { ...c, [product.id]: { product, qty } };
      if (!qty) delete next[product.id];
      return next;
    });
  }

  async function place(e) {
    e.preventDefault();
    if (!name.trim()) { setError('Enter your name'); return; }
    key.current ||= crypto.randomUUID();
    setBusy(true);
    setError('');
    try {
      const items = Object.values(cart).map((l) => ({ productId: l.product.id, quantity: l.qty }));
      setOrder(await api.checkout(key.current, name.trim(), items));
      setCart({});
      key.current = null;
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
      setRefresh((n) => n + 1);
    }
  }

  const lines = Object.values(cart);
  const total = lines.reduce((s, l) => s + l.product.price * l.qty, 0);

  return (
    <main>
      <h1>OrderMesh Store</h1>
      <div className="filters">
        <input aria-label="Search products" placeholder="Search products" value={q} onChange={(e) => setQ(e.target.value)} />
        <select aria-label="Category" value={category} onChange={(e) => setCategory(e.target.value)}>
          <option value="">All categories</option>
          {['Audio', 'Home', 'Office', 'Travel'].map((c) => <option key={c}>{c}</option>)}
        </select>
      </div>
      <div className="layout">
        <ul className="products">
          {list.map((p) => (
            <li key={p.id}>
              <h2>{p.name}</h2>
              <p>{money(p.price)} · {p.stock > 0 ? `${p.stock} left` : 'Sold out'}</p>
              <button disabled={p.stock === 0} onClick={() => change(p, 1)} aria-label={`Add ${p.name}`}>Add to cart</button>
            </li>
          ))}
          {!list.length && <li>No products match.</li>}
        </ul>
        <section aria-label="Cart">
          <h2>Cart</h2>
          {lines.map(({ product, qty }) => (
            <div className="line" key={product.id}>
              <span>{product.name} × {qty}</span>
              <button onClick={() => change(product, -1)} aria-label={`Remove one ${product.name}`}>−</button>
            </div>
          ))}
          {lines.length ? (
            <form onSubmit={place}>
              <p className="total">Total {money(total)}</p>
              <input aria-label="Your name" placeholder="Your name" value={name} onChange={(e) => setName(e.target.value)} />
              <button disabled={busy}>{busy ? 'Placing…' : 'Place order'}</button>
            </form>
          ) : <p>Your cart is empty.</p>}
          {error && <p role="alert">{error}</p>}
          {order && (
            <div aria-live="polite">
              <h2>Order {money(order.total)}</h2>
              {order.lines.map((l) => <p key={l.productId}>{l.quantity} × {l.productId}: {WORDS[l.status] || l.status}</p>)}
            </div>
          )}
        </section>
      </div>
    </main>
  );
}

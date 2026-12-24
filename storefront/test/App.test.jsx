import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import App from '../src/App.jsx';
import * as api from '../src/api.js';

vi.mock('../src/api.js');
const mouse = { id: 'ms-01', name: 'Wireless mouse', price: 29.5, stock: 2 };
const sold = { id: 'mc-01', name: 'USB microphone', price: 89, stock: 0 };
const order = (status) => ({ id: 'k', total: 59, lines: [{ productId: 'ms-01', quantity: 2, status }] });

beforeEach(() => { vi.resetAllMocks(); api.products.mockResolvedValue([mouse, sold]); });
afterEach(cleanup);

async function fillCart() {
  render(<App pollMs={10} />);
  fireEvent.click(await screen.findByLabelText('Add Wireless mouse'));
  fireEvent.click(screen.getByLabelText('Add Wireless mouse'));
  fireEvent.change(screen.getByLabelText('Your name'), { target: { value: 'Ana' } });
}
const place = () => fireEvent.click(screen.getByText('Place order'));

describe('storefront', () => {
  it('adds up the cart and blocks sold-out items', async () => {
    await fillCart();
    expect(screen.getByText('Total $59.00')).toBeTruthy();
    expect(screen.getByLabelText('Add USB microphone').disabled).toBe(true);
    fireEvent.click(screen.getByLabelText('Remove one Wireless mouse'));
    expect(screen.getByText('Total $29.50')).toBeTruthy();
  });

  it('asks for a name before ordering', async () => {
    await fillCart();
    fireEvent.change(screen.getByLabelText('Your name'), { target: { value: '  ' } });
    place();
    expect(screen.getByRole('alert').textContent).toBe('Enter your name');
    expect(api.checkout).not.toHaveBeenCalled();
  });

  it('reuses the same key when the first reply is lost', async () => {
    api.checkout.mockRejectedValueOnce(new Error('Network error')).mockResolvedValue(order('INVENTORY_RESERVED'));
    await fillCart();
    place();
    await screen.findByText('Network error');
    place();
    await screen.findByText(/Packed and ready/);
    expect(api.checkout.mock.calls[1][0]).toBe(api.checkout.mock.calls[0][0]);
    expect(api.checkout.mock.calls[0][2]).toEqual([{ productId: 'ms-01', quantity: 2 }]);
  });

  it('uses a new key once the cart changes', async () => {
    api.checkout.mockRejectedValue(new Error('not enough stock'));
    await fillCart();
    place();
    await screen.findByText('not enough stock');
    fireEvent.click(screen.getByLabelText('Remove one Wireless mouse'));
    place();
    await waitFor(() => expect(api.checkout).toHaveBeenCalledTimes(2));
    expect(api.checkout.mock.calls[1][0]).not.toBe(api.checkout.mock.calls[0][0]);
  });

  it('follows the order until it is finished, then stops asking', async () => {
    api.checkout.mockResolvedValue(order('PENDING'));
    api.getCheckout.mockResolvedValueOnce(order('CONFIRMED')).mockResolvedValue(order('INVENTORY_RESERVED'));
    await fillCart();
    place();
    await screen.findByText(/Packed and ready/);
    const calls = api.getCheckout.mock.calls.length;
    await new Promise((r) => setTimeout(r, 60));
    expect(api.getCheckout.mock.calls.length).toBe(calls);
  });
});

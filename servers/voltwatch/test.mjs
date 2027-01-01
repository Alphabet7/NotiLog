// node servers/voltwatch/test.mjs : proves the saved server code runs and still finds sales the way the live one does.
import assert from 'node:assert/strict';
import worker, { evaluate, packs } from './watch.mjs';

const p = packs[1], now = 20819 * 86400000 + 1000, fx = 1.4757258;
const variant = (o = {}) => ({ id: Number(p.id), title: 'CA', sku: p.sku, price: 16075, compare_at_price: 16075, available: true, ...o });
const run = (v, carts = [], history = []) => evaluate(p, { handle: p.slug, variants: [v] }, fx, history, carts, now);

// 8% off that only appears in the cart (the real New Year 2027 sale)
const cart = run(variant(), [{ n: 1, total: 14789, original: 16075, discount: 1286 }]);
assert.equal(cart.best.n, 1); assert.equal(cart.best.total, 14789); assert.equal(Math.round(cart.best.pct), 8);
// No sale, and a cheaper price per pack when buying 3
assert.equal(run(variant({ price: 16100, compare_at_price: null })).best, null);
assert.equal(run(variant(), [{ n: 3, total: 43403, original: 16075, discount: 4822 }]).best.n, 3);
// Sold out is never a deal; the US warehouse is refused
assert.equal(run(variant({ available: false, price: 9000 })).best, null);
assert.throws(() => run(variant({ title: 'US' })), /CA mismatch/);
// Feed endpoint
const env = { HISTORY: { get: async () => '{"rows":[]}' } };
assert.equal((await worker.fetch(new Request('https://x/v1'), env)).status, 200);
assert.equal((await worker.fetch(new Request('https://x/other'), env)).status, 404);
console.log('ok');

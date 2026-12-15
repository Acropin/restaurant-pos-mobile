import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { DatabaseSync } from 'node:sqlite';
import { createWorkerHandler, derToP1363 } from '../src/worker.mjs';
import { computeBillTotals, allocateEvenSplit, allocateBySeatSplit } from '../src/paiseMath.mjs';

const MIGRATION_SQL = fs.readFileSync(
  path.resolve(process.cwd(), 'backend/restro-pwa-waiter/migrations/0001_waiter_pilot.sql'),
  'utf8'
);

/**
 * Lightweight D1 adapter backed by real SQLite (node:sqlite DatabaseSync)
 * executing exact prepared parameterized SQL statements.
 */
function createSqliteD1() {
  const sqlite = new DatabaseSync(':memory:');
  sqlite.exec('PRAGMA foreign_keys = ON;');
  sqlite.exec(MIGRATION_SQL);

  return {
    sqlite,
    prepare(sql) {
      let bound = [];
      const stmtApi = {
        bind(...params) {
          bound = params.map((v) => (v === undefined ? null : v));
          return stmtApi;
        },
        async first() {
          const stmt = sqlite.prepare(sql);
          const row = stmt.get(...bound);
          return row ?? null;
        },
        async all() {
          const stmt = sqlite.prepare(sql);
          const results = stmt.all(...bound);
          return { results };
        },
        async run() {
          const stmt = sqlite.prepare(sql);
          const res = stmt.run(...bound);
          return { meta: { changes: Number(res.changes || 0) } };
        },
      };
      return stmtApi;
    },
  };
}

function b64url(input) {
  return Buffer.from(input)
    .toString('base64')
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/g, '');
}

function sha256Hex(text) {
  return crypto.createHash('sha256').update(text).digest('hex');
}

async function seedFixtureData(db, now) {
  db.sqlite.prepare(
    `INSERT INTO restaurants (id, slug, name, gst_enabled, service_charge_enabled, service_charge_bps, checkout_approval_enabled, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)`
  ).run('rest_spice', 'spice-garden', 'Spice Garden', 1, 0, 0, 1, now);

  db.sqlite.prepare(
    `INSERT INTO restaurants (id, slug, name, gst_enabled, service_charge_enabled, service_charge_bps, checkout_approval_enabled, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?)`
  ).run('rest_bistro', 'bistro-24', 'Bistro 24', 1, 1, 1000, 0, now);

  // Tables in Spice Garden
  db.sqlite.prepare(
    `INSERT INTO restaurant_tables (restaurant_id, table_id, table_number, section, capacity, shape, x_pos, y_pos, status, guest_count, active_menu_token, menu_path, updated_at_ms)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
  ).run('rest_spice', 'tbl_1', 1, 'Indoor', 4, 'ROUND', 0.2, 0.2, 'EMPTY', 0, 'tok_init_1', '/browse/spice-garden#t=tok_init_1', now);

  db.sqlite.prepare(
    `INSERT INTO restaurant_tables (restaurant_id, table_id, table_number, section, capacity, shape, x_pos, y_pos, status, guest_count, active_menu_token, menu_path, updated_at_ms)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
  ).run('rest_spice', 'tbl_2', 2, 'Patio', 4, 'SQUARE', 0.5, 0.2, 'EMPTY', 0, 'tok_init_2', '/browse/spice-garden#t=tok_init_2', now);

  // Tables in Bistro 24 (separate tenant)
  db.sqlite.prepare(
    `INSERT INTO restaurant_tables (restaurant_id, table_id, table_number, section, capacity, shape, x_pos, y_pos, status, guest_count, active_menu_token, menu_path, updated_at_ms)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
  ).run('rest_bistro', 'tbl_b1', 1, 'Indoor', 2, 'ROUND', 0.3, 0.3, 'EMPTY', 0, 'tok_b1', '/browse/bistro-24#t=tok_b1', now);

  // Menu items
  db.sqlite.prepare(
    `INSERT INTO menu_items (restaurant_id, item_id, name, category, station, price_paise, gst_bps, is_veg, is_sold_out, remaining_qty, updated_at_ms)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
  ).run('rest_spice', 'm_paneer', 'Paneer Tikka', 'Starters', 'TANDOOR', 32500, 500, 1, 0, 5, now);

  db.sqlite.prepare(
    `INSERT INTO menu_items (restaurant_id, item_id, name, category, station, price_paise, gst_bps, is_veg, is_sold_out, remaining_qty, updated_at_ms)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
  ).run('rest_spice', 'm_naan', 'Butter Garlic Naan', 'Breads', 'TANDOOR', 8500, 500, 1, 0, null, now);

  // Pending guest QR order
  db.sqlite.prepare(
    `INSERT INTO qr_orders (restaurant_id, qr_order_id, table_id, guest_label, items_summary, items_json, total_amount_paise, notes, status, received_at_ms)
     VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?)`
  ).run(
    'rest_spice',
    'qr_101',
    'tbl_1',
    'Table 1 Guest',
    '1x Paneer Tikka',
    JSON.stringify([
      { menuItemId: 'm_paneer', itemName: 'Paneer Tikka', station: 'TANDOOR', course: 'STARTER', quantity: 1, unitPricePaise: 32500, gstBps: 500 },
    ]),
    32500,
    'Less spicy',
    now
  );

  // Active service alert
  db.sqlite.prepare(
    `INSERT INTO service_alerts (restaurant_id, alert_id, table_id, type, message, is_acknowledged, is_resolved, created_at_ms)
     VALUES (?, ?, ?, 'GUEST_CALL', 'Water & cutlery requested', 0, 0, ?)`
  ).run('rest_spice', 'al_1', 'tbl_1', now);
}

function insertInvite(db, { rawToken, restaurantId, role = 'waiter', permissions = [], expiresAt, invitedEmail = null, revokedAt = null, now }) {
  db.sqlite.prepare(
    `INSERT INTO staff_invites (token_hash, restaurant_id, role, invited_email, permissions_json, created_by, expires_at, revoked_at, created_at)
     VALUES (?, ?, ?, ?, ?, 'owner_1', ?, ?, ?)`
  ).run(sha256Hex(rawToken), restaurantId, role, invitedEmail, JSON.stringify(permissions), expiresAt, revokedAt, now);
}

function makeTestHarness() {
  let currentNow = 1_750_000_000_000;
  const db = createSqliteD1();
  const worker = createWorkerHandler({
    googleVerifier: async (token) => {
      if (token === 'google_waiter_a') {
        return { sub: 'sub_waiter_a', email: 'waiter.a@acropin.com', name: 'Aarav Waiter' };
      }
      if (token === 'google_waiter_b') {
        return { sub: 'sub_waiter_b', email: 'waiter.b@acropin.com', name: 'Riya Waiter' };
      }
      if (token === 'google_owner_a') {
        return { sub: 'sub_owner_a', email: 'owner@acropin.com', name: 'Meera Owner' };
      }
      return null;
    },
  });

  const env = {
    DB: db,
    RESTO_WAITER_PACKAGE: 'com.aistudio.servedesk.wtqrk',
    RESTO_WAITER_SHA256: 'AA:BB:CC',
    RESTO_KITCHEN_PACKAGE: 'com.acropin.kitchen',
    RESTO_KITCHEN_SHA256: '11:22:33',
    nowMs: () => currentNow,
  };

  async function req(method, urlPath, { token, body, idempotencyKey } = {}) {
    const headers = { 'content-type': 'application/json' };
    if (token) headers.authorization = `Bearer ${token}`;
    if (idempotencyKey) headers['idempotency-key'] = idempotencyKey;
    const response = await worker.fetch(
      new Request(`https://api.acropin.test${urlPath}`, {
        method,
        headers,
        body: body !== undefined ? JSON.stringify(body) : undefined,
      }),
      env
    );
    const json = await response.json();
    return { status: response.status, json };
  }

  return {
    db,
    req,
    setNow: (ms) => { currentNow = ms; },
    getNow: () => currentNow,
    advance: (ms) => { currentNow += ms; },
  };
}

test('AssetLinks publishes both Waiter and Kitchen app verification entries', async () => {
  const h = makeTestHarness();
  const res = await h.req('GET', '/.well-known/assetlinks.json');
  assert.equal(res.status, 200);
  assert.equal(res.json.length, 2);
  assert.equal(res.json[0].target.package_name, 'com.aistudio.servedesk.wtqrk');
  assert.deepEqual(res.json[0].target.sha256_cert_fingerprints, ['AA:BB:CC']);
  assert.equal(res.json[1].target.package_name, 'com.acropin.kitchen');
});

test('Invite lifecycle: neutral 403 for expired/revoked/wrong-role/already-used, atomic single-use claim & idempotent retry', async () => {
  const h = makeTestHarness();
  await seedFixtureData(h.db, h.getNow());
  const now = h.getNow();

  insertInvite(h.db, { rawToken: 'inv_valid', restaurantId: 'rest_spice', role: 'waiter', permissions: ['MANAGE_STOCK'], expiresAt: now + 60_000, now });
  insertInvite(h.db, { rawToken: 'inv_expired', restaurantId: 'rest_spice', role: 'waiter', expiresAt: now - 1_000, now });
  insertInvite(h.db, { rawToken: 'inv_revoked', restaurantId: 'rest_spice', role: 'waiter', expiresAt: now + 60_000, revokedAt: now - 10, now });
  insertInvite(h.db, { rawToken: 'inv_kitchen', restaurantId: 'rest_spice', role: 'kitchen', expiresAt: now + 60_000, now });

  const s1 = await h.req('POST', '/api/staff/session', { body: { googleIdToken: 'google_waiter_a' } });
  assert.equal(s1.status, 200);
  assert.equal(s1.json.memberships.length, 0);
  const waiterAToken = s1.json.sessionToken;

  // Unsigned-in Google user cannot access restaurant without invite acceptance
  const forbiddenTables = await h.req('GET', '/api/staff/rest_spice/tables', { token: waiterAToken });
  assert.equal(forbiddenTables.status, 403);

  // Neutral 403 on expired, revoked, and kitchen invite on waiter accept endpoint
  for (const bad of ['inv_expired', 'inv_revoked', 'inv_kitchen', 'inv_missing']) {
    const r = await h.req('POST', '/api/staff/invites/accept', {
      token: waiterAToken,
      body: { inviteToken: bad, role: 'waiter' },
    });
    assert.equal(r.status, 403);
    assert.equal(r.json.message, 'Invite could not be accepted for this account.');
  }

  // Concurrent double-submit of same valid invite by Waiter A and Waiter B -> exactly one wins
  const s2 = await h.req('POST', '/api/staff/session', { body: { googleIdToken: 'google_waiter_b' } });
  const waiterBToken = s2.json.sessionToken;

  const [aClaim, bClaim] = await Promise.all([
    h.req('POST', '/api/staff/invites/accept', { token: waiterAToken, body: { inviteToken: 'inv_valid', role: 'waiter' }, idempotencyKey: 'claim-a' }),
    h.req('POST', '/api/staff/invites/accept', { token: waiterBToken, body: { inviteToken: 'inv_valid', role: 'waiter' }, idempotencyKey: 'claim-b' }),
  ]);
  const statuses = [aClaim.status, bClaim.status].sort();
  assert.deepEqual(statuses, [200, 403]);

  // Winning waiter retries cleanly with same idempotencyKey -> 200 idempotent replay
  const winnerToken = aClaim.status === 200 ? waiterAToken : waiterBToken;
  const retry = await h.req('POST', '/api/staff/invites/accept', {
    token: winnerToken,
    body: { inviteToken: 'inv_valid', role: 'waiter' },
    idempotencyKey: aClaim.status === 200 ? 'claim-a' : 'claim-b',
  });
  assert.equal(retry.status, 200);
  assert.equal(retry.json.acceptedMembership.restaurantId, 'rest_spice');
  assert.equal(retry.json.acceptedMembership.canManageStock, true);

  // Loser waiter still cannot access Spice Garden nor Bistro 24
  const loserToken = aClaim.status === 200 ? waiterBToken : waiterAToken;
  const crossCheck = await h.req('GET', '/api/staff/rest_spice/tables', { token: loserToken });
  assert.equal(crossCheck.status, 403);
});

test('Exact integer paise billing math & remainder-safe splits with optional service charge', () => {
  const bill = computeBillTotals({
    lines: [
      { quantity: 1, unit_price_paise: 10100, gst_bps: 500, status: 'SERVED' }, // ₹101.00 + 5% (505 paise)
      { quantity: 1, unit_price_paise: 9900, gst_bps: 500, status: 'SERVED' },  // ₹99.00 + 5% (495 paise)
      { quantity: 2, unit_price_paise: 5000, gst_bps: 500, status: 'CANCELLED' },
    ],
    gstEnabled: true,
    serviceChargeEnabled: false,
    serviceChargeBps: 1000,
    voluntaryTipPaise: 5000,
  });
  assert.equal(bill.subtotalPaise, 20000);
  assert.equal(bill.gstPaise, 1000);
  assert.equal(bill.serviceChargePaise, 0); // Service charge OFF by default
  assert.equal(bill.totalBeforeTipPaise, 21000);
  assert.equal(bill.totalWithTipPaise, 26000);

  // Remainder-safe 3-way split of 10000 paise (₹100.00): [3334, 3333, 3333]
  const split = allocateEvenSplit(10000, 3);
  assert.deepEqual(split.map((p) => p.amountPaise), [3334, 3333, 3333]);
  assert.equal(split.reduce((acc, p) => acc + p.amountPaise, 0), 10000);

  // When service charge IS enabled, GST is NEVER charged on service charge
  const withSc = computeBillTotals({
    lines: [{ quantity: 1, unit_price_paise: 100000, gst_bps: 500, status: 'SERVED' }],
    gstEnabled: true,
    serviceChargeEnabled: true,
    serviceChargeBps: 1000, // 10% = 10000 paise
    voluntaryTipPaise: 0,
  });
  assert.equal(withSc.subtotalPaise, 100000);
  assert.equal(withSc.gstPaise, 5000); // 5% of subtotal only
  assert.equal(withSc.serviceChargePaise, 10000);
  assert.equal(withSc.totalBeforeTipPaise, 115000);
});

test('Full Waiter workflows + owner-only QR rotation + role checks + non-paid failed checkout', async () => {
  const h = makeTestHarness();
  await seedFixtureData(h.db, h.getNow());
  const now = h.getNow();

  insertInvite(h.db, { rawToken: 'inv_w1', restaurantId: 'rest_spice', role: 'waiter', permissions: ['MANAGE_STOCK'], expiresAt: now + 60_000, now });
  h.db.sqlite.prepare(
    `INSERT OR IGNORE INTO staff_users (id, google_sub, email, display_name, created_at, updated_at)
     VALUES ('usr_sub_owner_a', 'sub_owner_a', 'owner@acropin.com', 'Meera Owner', ?, ?)`
  ).run(now, now);
  h.db.sqlite.prepare(
    `INSERT INTO staff_memberships (id, restaurant_id, user_id, role, permissions_json, status, created_at, updated_at)
     VALUES ('mem_owner', 'rest_spice', 'usr_sub_owner_a', 'owner', '[]', 'ACTIVE', ?, ?)`
  ).run(now, now);

  // Generate real EC P-256 KeyPair matching Android Keystore SHA256withECDSA DER output
  const { privateKey, publicKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'P-256' });
  const spkiBase64 = publicKey.export({ type: 'spki', format: 'der' }).toString('base64');
  const deviceKeyId = 'sdk_test_key_1';

  const waiterSession = await h.req('POST', '/api/staff/session', {
    body: { googleIdToken: 'google_waiter_a', deviceKeyId, publicKeyBase64: spkiBase64 },
  });
  const waiterToken = waiterSession.json.sessionToken;

  const accept = await h.req('POST', '/api/staff/invites/accept', {
    token: waiterToken,
    body: { inviteToken: 'inv_w1', role: 'waiter', deviceKeyId, publicKeyBase64: spkiBase64 },
  });
  assert.equal(accept.status, 200);

  // Waiter cannot access unjoined restaurant rest_bistro
  const bistroAttempt = await h.req('GET', '/api/staff/rest_bistro/tables', { token: waiterToken });
  assert.equal(bistroAttempt.status, 403);

  // Table QR: browse works for initial token; waiter CANNOT rotate; owner CAN rotate & invalidates old token
  const browseBefore = await h.req('GET', '/api/customer/browse/spice-garden?t=tok_init_1');
  assert.equal(browseBefore.status, 200);
  assert.equal(browseBefore.json.tableNumber, 1);

  const waiterRotate = await h.req('POST', '/api/staff/rest_spice/tables/tbl_1/actions', {
    token: waiterToken,
    body: { action: 'ROTATE_MENU_TOKEN' },
  });
  assert.equal(waiterRotate.status, 403);

  const ownerSession = await h.req('POST', '/api/staff/session', { body: { googleIdToken: 'google_owner_a' } });
  const ownerRotate = await h.req('POST', '/api/staff/rest_spice/tables/tbl_1/actions', {
    token: ownerSession.json.sessionToken,
    body: { action: 'ROTATE_MENU_TOKEN' },
  });
  assert.equal(ownerRotate.status, 200);
  const rotatedPath = ownerRotate.json.tables.find((t) => t.tableId === 'tbl_1').confirmedMenuPath;
  assert.match(rotatedPath, /^\/browse\/spice-garden#t=t_/);

  const browseOld = await h.req('GET', '/api/customer/browse/spice-garden?t=tok_init_1');
  assert.equal(browseOld.status, 404);
  const newToken = rotatedPath.split('#t=')[1];
  const browseNew = await h.req('GET', `/api/customer/browse/spice-garden?t=${newToken}`);
  assert.equal(browseNew.status, 200);

  // Submit Held order -> idempotent -> Fire held -> blocked on Waiter setting COOKING -> Kitchen marks READY -> Waiter marks SERVED
  const submitRes = await h.req('POST', '/api/staff/rest_spice/tables/tbl_1/orders', {
    token: waiterToken,
    idempotencyKey: 'ord-idem-1',
    body: {
      holdOnSubmit: true,
      guestCount: 4,
      items: [{ menuItemId: 'm_paneer', quantity: 2, seatNumber: 1, course: 'STARTER', notes: 'No onion' }],
    },
  });
  assert.equal(submitRes.status, 200);
  assert.equal(submitRes.json.status, 'HELD');
  const lineId = submitRes.json.orderLineIds[0];

  // Replay with same idempotencyKey does NOT double-decrement stock or duplicate order line
  const submitReplay = await h.req('POST', '/api/staff/rest_spice/tables/tbl_1/orders', {
    token: waiterToken,
    idempotencyKey: 'ord-idem-1',
    body: {
      holdOnSubmit: true,
      guestCount: 4,
      items: [{ menuItemId: 'm_paneer', quantity: 2, seatNumber: 1, course: 'STARTER', notes: 'No onion' }],
    },
  });
  assert.equal(submitReplay.status, 200);
  assert.deepEqual(submitReplay.json.orderLineIds, [lineId]);

  // Menu stock should be 5 - 2 = 3 (not 1)
  const menuRes = await h.req('GET', '/api/staff/rest_spice/menu', { token: waiterToken });
  assert.equal(menuRes.json.items.find((i) => i.id === 'm_paneer').remainingQty, 3);

  // Fire HELD -> RECEIVED works for waiter
  const fireRes = await h.req('PATCH', `/api/staff/rest_spice/orders/items/${lineId}/status`, {
    token: waiterToken,
    body: { status: 'RECEIVED' },
  });
  assert.equal(fireRes.status, 200);

  // Waiter trying Kitchen transition COOKING -> 403
  const kitchenBlock = await h.req('PATCH', `/api/staff/rest_spice/orders/items/${lineId}/status`, {
    token: waiterToken,
    body: { status: 'COOKING' },
  });
  assert.equal(kitchenBlock.status, 403);

  // Kitchen/Owner marks READY, Waiter marks SERVED
  const readyRes = await h.req('PATCH', `/api/staff/rest_spice/orders/items/${lineId}/status`, {
    token: ownerSession.json.sessionToken,
    body: { status: 'READY' },
  });
  assert.equal(readyRes.status, 200);
  const serveRes = await h.req('PATCH', `/api/staff/rest_spice/orders/items/${lineId}/status`, {
    token: waiterToken,
    body: { status: 'SERVED' },
  });
  assert.equal(serveRes.status, 200);

  // Approve guest QR order atomically (duplicate approve returns 409)
  const qrApprove = await h.req('POST', '/api/staff/rest_spice/qr-inbox/qr_101/approve', {
    token: waiterToken,
    idempotencyKey: 'qr-approve-1',
    body: { editedNotes: 'Extra mint chutney' },
  });
  assert.equal(qrApprove.status, 200);
  const qrDup = await h.req('POST', '/api/staff/rest_spice/qr-inbox/qr_101/approve', {
    token: waiterToken,
    idempotencyKey: 'qr-approve-other',
    body: { editedNotes: 'Dup' },
  });
  assert.equal(qrDup.status, 409);

  // Move tbl_1 to tbl_2 cleanly
  const moveRes = await h.req('POST', '/api/staff/rest_spice/tables/tbl_1/actions', {
    token: waiterToken,
    body: { action: 'MOVE_TABLE', targetTableId: 'tbl_2' },
  });
  assert.equal(moveRes.status, 200);
  assert.equal(moveRes.json.tables.find((t) => t.tableId === 'tbl_1').status, 'EMPTY');
  assert.notEqual(moveRes.json.tables.find((t) => t.tableId === 'tbl_2').status, 'EMPTY');

  // 10s Checkout Approval QR verification (DER ECDSA sig -> WebCrypto verify)
  function signApproval({ rid = 'rest_spice', tid = 'tbl_2', wid = 'usr_sub_waiter_a', jti = 'jti_1', ttlMs = 10_000 }) {
    const tNow = h.getNow();
    const payloadB64 = b64url(JSON.stringify({
      v: 1, alg: 'ES256', rid, tid, tbl: 2, wid, dkid: deviceKeyId, iat: tNow, exp: tNow + ttlMs, jti,
    }));
    const signingInput = `SD1.${payloadB64}`;
    const derSig = crypto.sign('sha256', Buffer.from(signingInput), privateKey);
    // Sanity test derToP1363 returns 64 bytes
    assert.equal(derToP1363(new Uint8Array(derSig)).length, 64);
    return `${signingInput}.${b64url(derSig)}`;
  }

  // Wrong table rejected
  const wrongTableRedeem = await h.req('POST', '/api/customer/rest_spice/checkout/redeem-approval', {
    body: { approvalToken: signApproval({ tid: 'tbl_1', jti: 'jti_wrong' }), tableId: 'tbl_2' },
  });
  assert.equal(wrongTableRedeem.status, 403);

  // Downstream checkout failure -> paymentRecorded false, bill still unsettled
  const failRedeem = await h.req('POST', '/api/customer/rest_spice/checkout/redeem-approval', {
    body: { approvalToken: signApproval({ jti: 'jti_fail' }), tableId: 'tbl_2', simulateCheckoutError: true },
  });
  assert.equal(failRedeem.status, 502);
  assert.equal(failRedeem.json.paymentRecorded, false);

  // Valid 10s approval succeeds & does NOT mark bill paid
  const okToken = signApproval({ jti: 'jti_ok' });
  const okRedeem = await h.req('POST', '/api/customer/rest_spice/checkout/redeem-approval', {
    body: { approvalToken: okToken, tableId: 'tbl_2' },
  });
  assert.equal(okRedeem.status, 200);
  assert.equal(okRedeem.json.approved, true);
  assert.equal(okRedeem.json.paymentRecorded, false);

  // Replay of same jti -> 409
  const replayRedeem = await h.req('POST', '/api/customer/rest_spice/checkout/redeem-approval', {
    body: { approvalToken: okToken, tableId: 'tbl_2' },
  });
  assert.equal(replayRedeem.status, 409);

  // Expired after 13s -> 403
  const expToken = signApproval({ jti: 'jti_exp' });
  h.advance(13_000);
  const expRedeem = await h.req('POST', '/api/customer/rest_spice/checkout/redeem-approval', {
    body: { approvalToken: expToken, tableId: 'tbl_2' },
  });
  assert.equal(expRedeem.status, 403);

  // Authoritative bill quote & settle
  const quote = await h.req('POST', '/api/staff/rest_spice/tables/tbl_2/bill/quote', {
    token: waiterToken,
    body: { splitMode: 'EQUAL', splitCount: 2, voluntaryTipPaise: 4000 },
  });
  assert.equal(quote.status, 200);
  assert.equal(quote.json.subtotalPaise, 3 * 32500);
  assert.equal(quote.json.serviceChargePaise, 0);

  const waiterSettleBlocked = await h.req('POST', '/api/staff/rest_spice/tables/tbl_2/bill/settle', {
    token: waiterToken,
    idempotencyKey: 'settle-tbl2-waiter-attempt',
    body: { splitMode: 'EQUAL', splitParts: quote.json.splitParts, voluntaryTipPaise: 4000, paymentMethod: 'UPI' },
  });
  assert.equal(waiterSettleBlocked.status, 403);
  assert.equal(waiterSettleBlocked.json.error, 'WAITER_SETTLEMENT_FORBIDDEN');

  const settle = await h.req('POST', '/api/staff/rest_spice/tables/tbl_2/bill/settle', {
    token: ownerSession.json.sessionToken,
    idempotencyKey: 'settle-tbl2-1',
    body: { splitMode: 'EQUAL', splitParts: quote.json.splitParts, voluntaryTipPaise: 4000, paymentMethod: 'UPI' },
  });
  assert.equal(settle.status, 200);
  assert.equal(settle.json.settled, true);

  // Acknowledge & resolve alert + fetch reports
  const ack = await h.req('POST', '/api/staff/rest_spice/alerts/al_1/ack', { token: waiterToken, body: {} });
  assert.equal(ack.status, 200);
  const resolve = await h.req('POST', '/api/staff/rest_spice/alerts/al_1/resolve', { token: waiterToken, body: {} });
  assert.equal(resolve.status, 200);

  const reports = await h.req('GET', '/api/staff/rest_spice/reports', { token: waiterToken });
  assert.equal(reports.status, 200);
  assert.equal(reports.json.settlements.length, 1);
  assert.equal(reports.json.settlements[0].totalPaidPaise, settle.json.totalWithTipPaise);
});

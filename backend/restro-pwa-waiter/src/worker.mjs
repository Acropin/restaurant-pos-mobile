/**
 * PROTOTYPE / NON-PRODUCTION LOCAL REFERENCE WORKER.
 * Used for contract prototyping and local automated tests; the live production backend
 * lives in external repository Acropin/restro-pwa.
 */
import { computeBillTotals, allocateEvenSplit, allocateBySeatSplit } from './paiseMath.mjs';

const encoder = new TextEncoder();
const DEFAULT_APP_LINK_HOST = 'unconfigured.invalid';
const WAITER_PACKAGE = 'com.aistudio.servedesk.wtqrk';
const APPROVAL_PREFIX = 'SD1.';
const MAX_APPROVAL_TTL_MS = 10_000;
const CLOCK_SKEW_MS = 2_000;
const SESSION_TTL_MS = 14 * 24 * 60 * 60 * 1000;

const LIVE_WAITER_CAPABILITIES = [
  'SEAT_TABLE',
  'MOVE_TABLE',
  'MERGE_TABLES',
  'MANAGE_MENU_STOCK',
  'SUBMIT_ORDER',
  'FIRE_COURSE',
  'SERVE_ORDER_LINE',
  'CANCEL_ITEM',
  'QR_INBOX',
  'ALERTS',
  'BILL_QUOTE',
  'CHECKOUT_APPROVAL_QR',
  'TABLE_MENU_QR',
  'REPORTS',
];

function json(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      'cache-control': 'no-store',
      ...extraHeaders,
    },
  });
}

function base64UrlToBytes(b64Url) {
  const padded = b64Url.replace(/-/g, '+').replace(/_/g, '/') +
    '==='.slice((b64Url.length + 3) % 4);
  const raw = atob(padded);
  const bytes = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i += 1) {
    bytes[i] = raw.charCodeAt(i);
  }
  return bytes;
}

function base64ToBytes(b64) {
  const raw = atob(b64);
  const bytes = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i += 1) {
    bytes[i] = raw.charCodeAt(i);
  }
  return bytes;
}

function bytesToBase64Url(bytes) {
  let binary = '';
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}

async function sha256Hex(input) {
  const digest = await crypto.subtle.digest('SHA-256', encoder.encode(input));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('');
}

function randomTokenHex(byteLen = 24) {
  const buf = new Uint8Array(byteLen);
  crypto.getRandomValues(buf);
  return [...buf].map((b) => b.toString(16).padStart(2, '0')).join('');
}

/**
 * Converts ASN.1 DER ECDSA (r, s) signature produced by Android Keystore SHA256withECDSA
 * into 64-byte IEEE P1363 format required by WebCrypto SubtleCrypto.verify().
 */
export function derToP1363(derBytes, componentBytes = 32) {
  if (!(derBytes instanceof Uint8Array) || derBytes.length === componentBytes * 2) {
    return derBytes;
  }
  let offset = 0;
  if (derBytes[offset++] !== 0x30) throw new Error('Invalid DER sequence');
  let seqLen = derBytes[offset++];
  if (seqLen & 0x80) {
    const lenBytes = seqLen & 0x7f;
    seqLen = 0;
    for (let i = 0; i < lenBytes; i += 1) {
      seqLen = (seqLen << 8) | derBytes[offset++];
    }
  }
  if (derBytes[offset++] !== 0x02) throw new Error('Invalid DER r tag');
  const rLen = derBytes[offset++];
  const rRaw = derBytes.subarray(offset, offset + rLen);
  offset += rLen;

  if (derBytes[offset++] !== 0x02) throw new Error('Invalid DER s tag');
  const sLen = derBytes[offset++];
  const sRaw = derBytes.subarray(offset, offset + sLen);

  const out = new Uint8Array(componentBytes * 2);
  const rCopy = rRaw.length > componentBytes ? rRaw.subarray(rRaw.length - componentBytes) : rRaw;
  const sCopy = sRaw.length > componentBytes ? sRaw.subarray(sRaw.length - componentBytes) : sRaw;
  out.set(rCopy, componentBytes - rCopy.length);
  out.set(sCopy, componentBytes * 2 - sCopy.length);
  return out;
}

async function verifyEs256Signature(spkiBase64, signingInput, signatureBase64Url) {
  const spkiBytes = base64ToBytes(spkiBase64);
  const key = await crypto.subtle.importKey(
    'spki',
    spkiBytes,
    { name: 'ECDSA', namedCurve: 'P-256' },
    false,
    ['verify']
  );
  const derSig = base64UrlToBytes(signatureBase64Url);
  const rawSig = derToP1363(derSig, 32);
  return crypto.subtle.verify(
    { name: 'ECDSA', hash: 'SHA-256' },
    key,
    rawSig,
    encoder.encode(signingInput)
  );
}

async function defaultVerifyGoogleIdToken(idToken, env) {
  if (!idToken || typeof idToken !== 'string') return null;
  const resp = await fetch(`https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(idToken)}`);
  if (!resp.ok) return null;
  const payload = await resp.json();
  if (env.GOOGLE_WEB_CLIENT_ID && payload.aud !== env.GOOGLE_WEB_CLIENT_ID) {
    return null;
  }
  if (!payload.sub || !payload.email) return null;
  if (payload.email_verified === 'false' || payload.email_verified === false) return null;
  return {
    sub: String(payload.sub),
    email: String(payload.email),
    name: String(payload.name || payload.email),
  };
}

function parseJsonSafe(str, fallback) {
  if (!str) return fallback;
  try {
    return JSON.parse(str);
  } catch {
    return fallback;
  }
}

function nowMs(env) {
  return typeof env.nowMs === 'function' ? env.nowMs() : Date.now();
}

function hasPermission(membership, perm) {
  if (!membership) return false;
  if (membership.role === 'owner' || membership.role === 'manager') return true;
  const perms = parseJsonSafe(membership.permissions_json, []);
  return Array.isArray(perms) && perms.includes(perm);
}

function mapRestaurantRow(row, env) {
  const role = String(row.role || 'waiter');
  const explicitPerms = parseJsonSafe(row.permissions_json, []);
  const canManageStock = role === 'owner' || role === 'manager' || explicitPerms.includes('MANAGE_STOCK');
  const canCancelCooked = role === 'owner' || role === 'manager' || explicitPerms.includes('CANCEL_COOKED');
  const canRotateQrToken = role === 'owner';

  const supported = new Set(LIVE_WAITER_CAPABILITIES);
  if (!canManageStock) supported.delete('MANAGE_MENU_STOCK');
  if (!canCancelCooked) supported.delete('CANCEL_COOKED');
  if (row.checkout_approval_enabled === 0) supported.delete('CHECKOUT_APPROVAL_QR');

  return {
    id: row.restaurant_id,
    name: row.restaurant_name,
    slug: row.restaurant_slug,
    customerWebDomain: env.CUSTOMER_WEB_ORIGIN || 'https://order.acropin.com',
    checkoutApprovalEnabled: Boolean(row.checkout_approval_enabled),
    gstEnabled: Boolean(row.gst_enabled),
    serviceChargeEnabled: Boolean(row.service_charge_enabled),
    serviceChargeBps: Number(row.service_charge_bps || 0),
    canManageStock,
    canCancelCooked,
    canRotateQrToken,
    supportedActions: [...supported],
  };
}

function mapMembershipRow(row, userId) {
  const role = String(row.role || 'waiter');
  const explicitPerms = parseJsonSafe(row.permissions_json, []);
  const canManageStock = role === 'owner' || role === 'manager' || explicitPerms.includes('MANAGE_STOCK');
  const canCancelCooked = role === 'owner' || role === 'manager' || explicitPerms.includes('CANCEL_COOKED');
  const canRotateQrToken = role === 'owner';

  return {
    id: row.id || `mem_${row.restaurant_id}_${userId || row.user_id || ''}`,
    restaurantId: row.restaurant_id,
    staffId: userId || row.user_id || '',
    role,
    isActive: row.status ? row.status === 'ACTIVE' : true,
    canManageStock,
    canCancelCooked,
    canRotateQrToken,
    permissions: explicitPerms,
  };
}

async function readJsonBody(request) {
  const raw = await request.text();
  if (!raw) return { raw: '{}', data: {} };
  return { raw, data: JSON.parse(raw) };
}

async function loadAuthenticatedUser(request, db, now) {
  const auth = request.headers.get('authorization') || '';
  if (!auth.startsWith('Bearer ')) return null;
  const rawToken = auth.slice(7).trim();
  if (!rawToken) return null;
  const tokenHash = await sha256Hex(rawToken);
  const session = await db
    .prepare('SELECT user_id, email, display_name, expires_at, revoked_at FROM staff_sessions WHERE token_hash = ?')
    .bind(tokenHash)
    .first();
  if (!session || session.revoked_at != null || Number(session.expires_at) <= now) {
    return null;
  }
  return {
    userId: session.user_id,
    email: session.email,
    displayName: session.display_name,
  };
}

async function loadUserMemberships(db, userId) {
  const rows = await db
    .prepare(
      `SELECT m.id, m.restaurant_id, m.user_id, m.role, m.permissions_json, m.status,
              r.slug AS restaurant_slug, r.name AS restaurant_name,
              r.checkout_approval_enabled, r.gst_enabled, r.service_charge_enabled, r.service_charge_bps
       FROM staff_memberships m
       JOIN restaurants r ON r.id = m.restaurant_id
       WHERE m.user_id = ? AND m.status = 'ACTIVE'
       ORDER BY r.name ASC`
    )
    .bind(userId)
    .all();
  return rows.results || [];
}

async function loadMembership(db, restaurantKey, userId) {
  return db
    .prepare(
      `SELECT m.*, r.slug AS restaurant_slug, r.name AS restaurant_name,
              r.checkout_approval_enabled, r.gst_enabled, r.service_charge_enabled, r.service_charge_bps
       FROM staff_memberships m
       JOIN restaurants r ON r.id = m.restaurant_id
       WHERE m.user_id = ? AND m.status = 'ACTIVE' AND (m.restaurant_id = ? OR r.slug = ?)`
    )
    .bind(userId, restaurantKey, restaurantKey)
    .first();
}

async function loadRestaurantByKey(db, restaurantKey) {
  return db
    .prepare('SELECT * FROM restaurants WHERE id = ? OR slug = ?')
    .bind(restaurantKey, restaurantKey)
    .first();
}

async function checkIdempotency(db, scopeKey, idempotencyKey, requestRaw) {
  if (!idempotencyKey) return { hit: false, requestHash: '' };
  const requestHash = await sha256Hex(requestRaw || '');
  const existing = await db
    .prepare('SELECT request_hash, status_code, response_json FROM idempotency_records WHERE scope_key = ? AND idempotency_key = ?')
    .bind(scopeKey, idempotencyKey)
    .first();
  if (!existing) return { hit: false, requestHash };
  if (existing.request_hash !== requestHash) {
    return {
      hit: true,
      response: json({ error: 'IDEMPOTENCY_CONFLICT', message: 'Idempotency key reused with different payload' }, 409),
    };
  }
  return {
    hit: true,
    response: new Response(existing.response_json, {
      status: Number(existing.status_code),
      headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
    }),
  };
}

async function saveIdempotency(db, scopeKey, idempotencyKey, requestHash, statusCode, payload, now) {
  if (!idempotencyKey) return;
  await db
    .prepare(
      `INSERT OR IGNORE INTO idempotency_records (scope_key, idempotency_key, request_hash, status_code, response_json, created_at_ms)
       VALUES (?, ?, ?, ?, ?, ?)`
    )
    .bind(scopeKey, idempotencyKey, requestHash, statusCode, JSON.stringify(payload), now)
    .run();
}

async function buildTableRows(db, restaurant, now) {
  const tablesRes = await db
    .prepare('SELECT * FROM restaurant_tables WHERE restaurant_id = ? ORDER BY table_number ASC')
    .bind(restaurant.id)
    .all();
  const linesRes = await db
    .prepare("SELECT * FROM order_lines WHERE restaurant_id = ? AND status != 'CANCELLED' ORDER BY created_at_ms ASC")
    .bind(restaurant.id)
    .all();

  const linesByTable = new Map();
  for (const line of linesRes.results || []) {
    const arr = linesByTable.get(line.table_id) || [];
    arr.push(line);
    linesByTable.set(line.table_id, arr);
  }

  return (tablesRes.results || []).map((t) => {
    const tLines = linesByTable.get(t.table_id) || [];
    const totals = computeBillTotals({
      lines: tLines,
      gstEnabled: Boolean(restaurant.gst_enabled),
      serviceChargeEnabled: Boolean(restaurant.service_charge_enabled),
      serviceChargeBps: Number(restaurant.service_charge_bps || 0),
    });
    const hasReady = tLines.some((l) => l.status === 'READY');
    const hasCooking = tLines.some((l) => l.status === 'COOKING' || l.status === 'RECEIVED');
    const hasHeld = tLines.some((l) => l.status === 'HELD');
    let computedStatus = t.status || 'EMPTY';
    if (computedStatus !== 'BILL_PENDING') {
      if (hasReady) computedStatus = 'READY_TO_SERVE';
      else if (hasCooking) computedStatus = 'BEING_COOKED';
      else if (tLines.length > 0 || (t.guest_count > 0 && computedStatus === 'EMPTY')) computedStatus = 'ORDER_PLACED';
      else if (t.guest_count === 0) computedStatus = 'EMPTY';
    }
    const leadLine = tLines.find((l) => l.status === 'READY') || tLines[0];
    return {
      id: t.table_id,
      tableId: t.table_id,
      tableNumber: Number(t.table_number),
      section: t.section,
      capacity: t.capacity,
      shape: t.shape,
      xPos: t.x_pos,
      yPos: t.y_pos,
      status: computedStatus,
      guestCount: t.guest_count,
      ownerWaiterId: t.assigned_waiter_id,
      ownerWaiterName: t.assigned_waiter_name,
      runningTotalPaise: totals.totalBeforeTipPaise,
      subtotalPaise: totals.subtotalPaise,
      gstPaise: totals.gstPaise,
      activeCourse: hasHeld ? 'MAIN' : (leadLine ? leadLine.course : 'STARTER'),
      currentItemSummary: leadLine ? `${leadLine.quantity}x ${leadLine.item_name}` : '',
      confirmedMenuPath: t.menu_path,
      qrPath: t.menu_path,
      seatedAtMillis: t.seated_at_ms,
      updatedAtMillis: Math.max(t.updated_at_ms || 0, now),
    };
  });
}

function splitCsv(value) {
  return String(value || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
}

export function createWorkerHandler({ googleVerifier } = {}) {
  const verifyGoogle = googleVerifier || defaultVerifyGoogleIdToken;

  return {
    async fetch(request, env) {
      const url = new URL(request.url);
      const path = url.pathname;
      const method = request.method.toUpperCase();
      const db = env.DB;
      const now = nowMs(env);

      // 1. Android App Links assetlinks.json (Waiter + Kitchen)
      if (method === 'GET' && path === '/.well-known/assetlinks.json') {
        const waiterPackage = env.RESTO_WAITER_PACKAGE || WAITER_PACKAGE;
        const waiterFingerprints = splitCsv(env.RESTO_WAITER_SHA256);
        const kitchenPackage = env.RESTO_KITCHEN_PACKAGE || '';
        const kitchenFingerprints = splitCsv(env.RESTO_KITCHEN_SHA256);

        const statements = [
          {
            relation: ['delegate_permission/common.handle_all_urls'],
            target: {
              namespace: 'android_app',
              package_name: waiterPackage,
              sha256_cert_fingerprints: waiterFingerprints,
            },
          },
        ];
        if (kitchenPackage) {
          statements.push({
            relation: ['delegate_permission/common.handle_all_urls'],
            target: {
              namespace: 'android_app',
              package_name: kitchenPackage,
              sha256_cert_fingerprints: kitchenFingerprints,
            },
          });
        }
        return json(statements, 200, { 'cache-control': 'public, max-age=300' });
      }

      // 2. Customer menu browse resolution by #t= opaque token (owner-only rotation invalidates superseded tokens)
      const customerBrowseMatch = path.match(/^\/api\/customer\/browse\/([^/]+)$/);
      if (method === 'GET' && customerBrowseMatch) {
        const slug = decodeURIComponent(customerBrowseMatch[1]);
        const token = url.searchParams.get('t') || '';
        if (!token) {
          return json({ error: 'TOKEN_REQUIRED', message: 'Table menu token is required' }, 400);
        }
        const restaurant = await db.prepare('SELECT * FROM restaurants WHERE slug = ?').bind(slug).first();
        if (!restaurant) return json({ error: 'RESTAURANT_NOT_FOUND' }, 404);
        const table = await db
          .prepare('SELECT table_id, table_number, section, menu_path FROM restaurant_tables WHERE restaurant_id = ? AND active_menu_token = ?')
          .bind(restaurant.id, token)
          .first();
        if (!table) {
          return json({ error: 'INVALID_OR_ROTATED_TOKEN', message: 'This table QR code is invalid or has been replaced.' }, 404);
        }
        const menuRes = await db
          .prepare('SELECT item_id, name, category, price_paise, is_veg, is_jain, is_sold_out FROM menu_items WHERE restaurant_id = ? AND is_sold_out = 0 ORDER BY category, name')
          .bind(restaurant.id)
          .all();
        return json({
          restaurantId: restaurant.id,
          restaurantSlug: restaurant.slug,
          restaurantName: restaurant.name,
          tableId: table.table_id,
          tableNumber: table.table_number,
          section: table.section,
          menuItems: menuRes.results || [],
        });
      }

      // 3. Customer Checkout Approval QR verification & one-time redemption (never marks bill settled!)
      const customerRedeemMatch = path.match(/^\/api\/customer\/([^/]+)\/checkout\/redeem-approval$/);
      if (method === 'POST' && customerRedeemMatch) {
        const restaurantKey = decodeURIComponent(customerRedeemMatch[1]);
        const { raw, data } = await readJsonBody(request);
        const approvalToken = String(data.approvalToken || '').trim();
        const expectedTableId = String(data.tableId || '').trim();
        const idempotencyKey = request.headers.get('idempotency-key') || data.idempotencyKey || '';

        const restaurant = await loadRestaurantByKey(db, restaurantKey);
        if (!restaurant) return json({ error: 'RESTAURANT_NOT_FOUND' }, 404);
        if (!restaurant.checkout_approval_enabled) {
          return json({ error: 'CHECKOUT_APPROVAL_DISABLED', message: 'Checkout approval is disabled for this restaurant.' }, 403);
        }
        if (!approvalToken.startsWith(APPROVAL_PREFIX)) {
          return json({ error: 'MALFORMED_TOKEN', message: 'Invalid approval QR format.' }, 400);
        }

        const parts = approvalToken.split('.');
        if (parts.length !== 3) {
          return json({ error: 'MALFORMED_TOKEN', message: 'Invalid approval QR format.' }, 400);
        }
        let claims;
        try {
          claims = JSON.parse(new TextDecoder().decode(base64UrlToBytes(parts[1])));
        } catch {
          return json({ error: 'MALFORMED_CLAIMS', message: 'Corrupted approval payload.' }, 400);
        }

        if (claims.v !== 1 || !claims.rid || !claims.tid || !claims.wid || !claims.dkid || !claims.jti) {
          return json({ error: 'INVALID_CLAIMS' }, 400);
        }
        if (claims.rid !== restaurant.id && claims.rid !== restaurant.slug) {
          return json({ error: 'RESTAURANT_MISMATCH', message: 'Approval QR belongs to another restaurant.' }, 403);
        }
        if (expectedTableId && claims.tid !== expectedTableId) {
          return json({ error: 'TABLE_MISMATCH', message: 'Approval QR is for a different table.' }, 403);
        }
        const iat = Number(claims.iat);
        const exp = Number(claims.exp);
        if (!Number.isFinite(iat) || !Number.isFinite(exp) || exp <= iat || (exp - iat) > MAX_APPROVAL_TTL_MS + 1000) {
          return json({ error: 'INVALID_TTL', message: 'Approval QR lifetime exceeds 10 seconds.' }, 403);
        }
        if (now + CLOCK_SKEW_MS < iat) {
          return json({ error: 'TOKEN_NOT_YET_VALID' }, 403);
        }
        if (now - CLOCK_SKEW_MS > exp) {
          return json({ error: 'TOKEN_EXPIRED', message: 'Checkout Approval QR expired (10s window).' }, 403);
        }

        const idem = await checkIdempotency(db, `redeem:${restaurant.id}`, idempotencyKey, raw);
        if (idem.hit) return idem.response;

        const membership = await db
          .prepare("SELECT role, status FROM staff_memberships WHERE restaurant_id = ? AND user_id = ? AND status = 'ACTIVE'")
          .bind(restaurant.id, claims.wid)
          .first();
        if (!membership) {
          return json({ error: 'STAFF_MEMBERSHIP_REVOKED', message: 'Approving waiter no longer has active access.' }, 403);
        }

        const deviceKey = await db
          .prepare('SELECT public_key_base64, revoked_at FROM staff_device_keys WHERE device_key_id = ? AND restaurant_id = ? AND user_id = ?')
          .bind(claims.dkid, restaurant.id, claims.wid)
          .first();
        if (!deviceKey || deviceKey.revoked_at != null) {
          return json({ error: 'DEVICE_KEY_REVOKED', message: 'Waiter signing key is revoked or unregistered.' }, 403);
        }

        const signingInput = `${parts[0]}.${parts[1]}`;
        let validSig = false;
        try {
          validSig = await verifyEs256Signature(deviceKey.public_key_base64, signingInput, parts[2]);
        } catch {
          validSig = false;
        }
        if (!validSig) {
          return json({ error: 'INVALID_SIGNATURE', message: 'Approval signature check failed.' }, 403);
        }

        // Simulate downstream checkout failure before redeeming jti so failed checkout does NOT mark paid or waste token unnecessarily
        if (data.simulateCheckoutError === true) {
          return json({
            approved: false,
            paymentRecorded: false,
            error: 'CHECKOUT_DOWNSTREAM_ERROR',
            message: 'Checkout confirmation failed; bill remains unpaid.',
          }, 502);
        }

        // Atomic single-use jti redemption
        const insertRes = await db
          .prepare(
            `INSERT OR IGNORE INTO checkout_approval_redemptions
             (restaurant_id, jti, table_id, waiter_id, device_key_id, iat_ms, exp_ms, redeemed_at_ms)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?)`
          )
          .bind(restaurant.id, claims.jti, claims.tid, claims.wid, claims.dkid, iat, exp, now)
          .run();

        if (!insertRes.meta || insertRes.meta.changes === 0) {
          return json({ error: 'REPLAY_DETECTED', message: 'Approval QR was already redeemed.' }, 409);
        }

        const responsePayload = {
          approved: true,
          paymentRecorded: false, // Explicitly distinct: staff checkout approval unlocks checkout, payment requires server settlement.
          restaurantId: restaurant.id,
          tableId: claims.tid,
          waiterId: claims.wid,
          redemptionId: claims.jti,
          redeemedAtMillis: now,
        };
        await saveIdempotency(db, `redeem:${restaurant.id}`, idempotencyKey, idem.requestHash, 200, responsePayload, now);
        return json(responsePayload, 200);
      }

      // 4. Staff Session (Google ID Token -> Session + Active Memberships + Optional Key Enrollment)
      if (method === 'POST' && path === '/api/staff/session') {
        const { data } = await readJsonBody(request);
        const rawGoogleToken = data.googleIdToken || data.idToken;
        const verified = await verifyGoogle(rawGoogleToken, env);
        if (!verified) {
          return json({ error: 'INVALID_GOOGLE_TOKEN', message: 'Google sign-in verification failed.' }, 401);
        }
        const userId = `usr_${verified.sub}`;
        await db
          .prepare(
            `INSERT INTO staff_users (id, google_sub, email, display_name, created_at, updated_at)
             VALUES (?, ?, ?, ?, ?, ?)
             ON CONFLICT(google_sub) DO UPDATE SET email = excluded.email, display_name = excluded.display_name, updated_at = excluded.updated_at`
          )
          .bind(userId, verified.sub, verified.email, verified.name, now, now)
          .run();

        const rawSessionToken = `ss_${randomTokenHex(24)}`;
        const sessionHash = await sha256Hex(rawSessionToken);
        const expiresAt = now + SESSION_TTL_MS;
        await db
          .prepare(
            `INSERT INTO staff_sessions (token_hash, user_id, email, display_name, expires_at, revoked_at, created_at)
             VALUES (?, ?, ?, ?, ?, NULL, ?)`
          )
          .bind(sessionHash, userId, verified.email, verified.name, expiresAt, now)
          .run();

        const membershipsRaw = await loadUserMemberships(db, userId);

        if (data.deviceKeyId && data.publicKeyBase64) {
          for (const m of membershipsRaw) {
            await db
              .prepare(
                `INSERT INTO staff_device_keys (device_key_id, restaurant_id, user_id, public_key_base64, algorithm, revoked_at, created_at, last_seen_at)
                 VALUES (?, ?, ?, ?, 'EC_P256_SHA256', NULL, ?, ?)
                 ON CONFLICT(device_key_id, restaurant_id, user_id) DO UPDATE SET public_key_base64 = excluded.public_key_base64, revoked_at = NULL, last_seen_at = excluded.last_seen_at`
              )
              .bind(String(data.deviceKeyId), m.restaurant_id, userId, String(data.publicKeyBase64), now, now)
              .run();
          }
        }

        return json({
          sessionToken: rawSessionToken,
          expiresAtMillis: expiresAt,
          activeRestaurantId: membershipsRaw[0]?.restaurant_id || null,
          staff: { id: userId, email: verified.email, name: verified.name },
          restaurants: membershipsRaw.map((m) => mapRestaurantRow(m, env)),
          memberships: membershipsRaw.map((m) => mapMembershipRow(m, userId)),
        });
      }

      // All endpoints below require a valid staff Bearer session
      const authUser = await loadAuthenticatedUser(request, db, now);
      if (!authUser) {
        return json({ error: 'SESSION_EXPIRED', message: 'Please sign in again.' }, 401);
      }

      // 5. Fetch current memberships
      if (method === 'GET' && path === '/api/staff/memberships') {
        const rows = await loadUserMemberships(db, authUser.userId);
        return json({
          staffId: authUser.userId,
          restaurants: rows.map((m) => mapRestaurantRow(m, env)),
          memberships: rows.map((m) => mapMembershipRow(m, authUser.userId)),
        });
      }

      // 6. Enroll/Refresh Keystore Device Public Key for an authorized restaurant
      if (method === 'POST' && path === '/api/staff/device-keys') {
        const { data } = await readJsonBody(request);
        const membership = await loadMembership(db, String(data.restaurantId || ''), authUser.userId);
        if (!membership) return json({ error: 'FORBIDDEN', message: 'Access forbidden.' }, 403);
        const deviceKeyId = String(data.deviceKeyId || '').trim();
        const publicKeyBase64 = String(data.publicKeyBase64 || '').trim();
        if (!deviceKeyId || !publicKeyBase64) {
          return json({ error: 'INVALID_DEVICE_KEY' }, 400);
        }
        await db
          .prepare(
            `INSERT INTO staff_device_keys (device_key_id, restaurant_id, user_id, public_key_base64, algorithm, revoked_at, created_at, last_seen_at)
             VALUES (?, ?, ?, ?, 'EC_P256_SHA256', NULL, ?, ?)
             ON CONFLICT(device_key_id, restaurant_id, user_id) DO UPDATE SET public_key_base64 = excluded.public_key_base64, revoked_at = NULL, last_seen_at = excluded.last_seen_at`
          )
          .bind(deviceKeyId, membership.restaurant_id, authUser.userId, publicKeyBase64, now, now)
          .run();
        return json({ enrolled: true, restaurantId: membership.restaurant_id, deviceKeyId });
      }

      // 7. Accept Waiter Invite (neutral 403 for invalid/expired/revoked/wrong-account, atomic single-use)
      if (method === 'POST' && path === '/api/staff/invites/accept') {
        const { raw, data } = await readJsonBody(request);
        const inviteToken = String(data.inviteToken || '').trim();
        const role = String(data.role || '').trim();
        if (!inviteToken || role !== 'waiter') {
          return json({ error: 'INVITE_FORBIDDEN', message: 'Invite could not be accepted for this account.' }, 403);
        }
        const tokenHash = await sha256Hex(inviteToken);
        const idemKey = request.headers.get('idempotency-key') || `invite:${tokenHash}:${authUser.userId}`;
        const idem = await checkIdempotency(db, `invite:${authUser.userId}`, idemKey, raw);
        if (idem.hit) return idem.response;

        const invite = await db
          .prepare('SELECT * FROM staff_invites WHERE token_hash = ?')
          .bind(tokenHash)
          .first();
        if (!invite || invite.revoked_at != null || Number(invite.expires_at) <= now || invite.role !== 'waiter') {
          return json({ error: 'INVITE_FORBIDDEN', message: 'Invite could not be accepted for this account.' }, 403);
        }
        if (invite.invited_email && invite.invited_email.toLowerCase() !== authUser.email.toLowerCase()) {
          return json({ error: 'INVITE_FORBIDDEN', message: 'Invite could not be accepted for this account.' }, 403);
        }
        // Idempotent retry if the same user already redeemed this exact invite
        if (invite.used_at != null && invite.used_by_user_id !== authUser.userId) {
          return json({ error: 'INVITE_FORBIDDEN', message: 'Invite could not be accepted for this account.' }, 403);
        }

        if (invite.used_at == null) {
          const claim = await db
            .prepare(
              `UPDATE staff_invites
               SET used_at = ?, used_by_user_id = ?
               WHERE token_hash = ? AND used_at IS NULL AND revoked_at IS NULL AND expires_at > ?`
            )
            .bind(now, authUser.userId, tokenHash, now)
            .run();
          if (!claim.meta || claim.meta.changes === 0) {
            return json({ error: 'INVITE_FORBIDDEN', message: 'Invite could not be accepted for this account.' }, 403);
          }
        }

        const membershipId = `mem_${invite.restaurant_id}_${authUser.userId}`;
        await db
          .prepare(
            `INSERT INTO staff_memberships (id, restaurant_id, user_id, role, permissions_json, status, created_at, updated_at)
             VALUES (?, ?, ?, 'waiter', ?, 'ACTIVE', ?, ?)
             ON CONFLICT(restaurant_id, user_id) DO UPDATE SET role = 'waiter', permissions_json = excluded.permissions_json, status = 'ACTIVE', updated_at = excluded.updated_at`
          )
          .bind(membershipId, invite.restaurant_id, authUser.userId, invite.permissions_json || '[]', now, now)
          .run();

        if (data.deviceKeyId && data.publicKeyBase64) {
          await db
            .prepare(
              `INSERT INTO staff_device_keys (device_key_id, restaurant_id, user_id, public_key_base64, algorithm, revoked_at, created_at, last_seen_at)
               VALUES (?, ?, ?, ?, 'EC_P256_SHA256', NULL, ?, ?)
               ON CONFLICT(device_key_id, restaurant_id, user_id) DO UPDATE SET public_key_base64 = excluded.public_key_base64, revoked_at = NULL, last_seen_at = excluded.last_seen_at`
            )
            .bind(String(data.deviceKeyId), invite.restaurant_id, authUser.userId, String(data.publicKeyBase64), now, now)
            .run();
        }

        const membershipsRaw = await loadUserMemberships(db, authUser.userId);
        const acceptedRow = membershipsRaw.find((m) => m.restaurant_id === invite.restaurant_id);
        const restaurantDto = mapRestaurantRow(acceptedRow, env);
        const membershipDto = mapMembershipRow(acceptedRow, authUser.userId);
        const payload = {
          restaurant: restaurantDto,
          membership: membershipDto,
          acceptedMembership: { ...membershipDto, restaurantSlug: restaurantDto.slug, restaurantName: restaurantDto.name },
          restaurants: membershipsRaw.map((m) => mapRestaurantRow(m, env)),
          memberships: membershipsRaw.map((m) => mapMembershipRow(m, authUser.userId)),
        };
        await saveIdempotency(db, `invite:${authUser.userId}`, idemKey, idem.requestHash, 200, payload, now);
        return json(payload);
      }

      // Tenant-scoped staff routes: /api/staff/{restaurant}/...
      const tenantMatch = path.match(/^\/api\/staff\/([^/]+)\/(.+)$/);
      if (!tenantMatch) {
        return json({ error: 'NOT_FOUND' }, 404);
      }
      const restaurantKey = decodeURIComponent(tenantMatch[1]);
      const subPath = tenantMatch[2];

      const membership = await loadMembership(db, restaurantKey, authUser.userId);
      if (!membership) {
        return json({ error: 'FORBIDDEN', message: 'You do not have active access to this restaurant.' }, 403);
      }
      const restaurant = {
        id: membership.restaurant_id,
        slug: membership.restaurant_slug,
        name: membership.restaurant_name,
        gst_enabled: membership.gst_enabled,
        service_charge_enabled: membership.service_charge_enabled,
        service_charge_bps: membership.service_charge_bps,
        checkout_approval_enabled: membership.checkout_approval_enabled,
      };
      const idempotencyKey = request.headers.get('idempotency-key') || '';

      // GET /tables
      if (method === 'GET' && subPath === 'tables') {
        const tables = await buildTableRows(db, restaurant, now);
        const restDto = mapRestaurantRow(membership, env);
        return json({
          restaurant: restDto,
          restaurantId: restaurant.id,
          restaurantName: restaurant.name,
          restaurantSlug: restaurant.slug,
          customerWebDomain: restDto.customerWebDomain,
          checkoutApprovalEnabled: restDto.checkoutApprovalEnabled,
          supportedActions: restDto.supportedActions,
          tables,
        });
      }

      // POST /tables/{tableId}/actions
      const tableActionMatch = subPath.match(/^tables\/([^/]+)\/actions$/);
      if (method === 'POST' && tableActionMatch) {
        const tableId = decodeURIComponent(tableActionMatch[1]);
        const { raw, data } = await readJsonBody(request);
        const idem = await checkIdempotency(db, `tableAction:${restaurant.id}:${tableId}`, idempotencyKey, raw);
        if (idem.hit) return idem.response;

        const table = await db
          .prepare('SELECT * FROM restaurant_tables WHERE restaurant_id = ? AND table_id = ?')
          .bind(restaurant.id, tableId)
          .first();
        if (!table) return json({ error: 'TABLE_NOT_FOUND' }, 404);

        const action = String(data.action || '').toUpperCase();
        if (action === 'ROTATE_MENU_TOKEN') {
          if (membership.role !== 'owner') {
            return json({ error: 'OWNER_ONLY', message: 'Only restaurant owners can rotate table QR tokens.' }, 403);
          }
          const newToken = `t_${randomTokenHex(12)}`;
          const newPath = `/browse/${restaurant.slug}#t=${newToken}`;
          await db
            .prepare('UPDATE restaurant_tables SET active_menu_token = ?, menu_path = ?, updated_at_ms = ? WHERE restaurant_id = ? AND table_id = ?')
            .bind(newToken, newPath, now, restaurant.id, tableId)
            .run();
        } else if (action === 'SEAT_TABLE') {
          const guestCount = Math.max(1, Math.min(20, Math.trunc(Number(data.guestCount) || 2)));
          await db
            .prepare(
              `UPDATE restaurant_tables
               SET guest_count = ?, status = CASE WHEN status = 'EMPTY' THEN 'SEATED' ELSE status END,
                   assigned_waiter_id = COALESCE(assigned_waiter_id, ?),
                   assigned_waiter_name = COALESCE(assigned_waiter_name, ?),
                   seated_at_ms = COALESCE(seated_at_ms, ?),
                   updated_at_ms = ?
               WHERE restaurant_id = ? AND table_id = ?`
            )
            .bind(guestCount, authUser.userId, authUser.displayName, now, now, restaurant.id, tableId)
            .run();
        } else if (action === 'MOVE_TABLE') {
          const targetTableId = String(data.targetTableId || '').trim();
          const target = await db
            .prepare('SELECT * FROM restaurant_tables WHERE restaurant_id = ? AND table_id = ?')
            .bind(restaurant.id, targetTableId)
            .first();
          if (!target) return json({ error: 'TARGET_TABLE_NOT_FOUND' }, 404);
          if (target.status !== 'EMPTY' && target.guest_count > 0) {
            return json({ error: 'TARGET_TABLE_OCCUPIED', message: 'Target table is currently occupied. Use Merge instead.' }, 409);
          }
          await db
            .prepare("UPDATE order_lines SET table_id = ? WHERE restaurant_id = ? AND table_id = ? AND status != 'CANCELLED'")
            .bind(targetTableId, restaurant.id, tableId)
            .run();
          await db
            .prepare(
              `UPDATE restaurant_tables
               SET guest_count = ?, status = ?, assigned_waiter_id = ?, assigned_waiter_name = ?, seated_at_ms = ?, updated_at_ms = ?
               WHERE restaurant_id = ? AND table_id = ?`
            )
            .bind(Math.max(1, table.guest_count), table.status === 'EMPTY' ? 'SEATED' : table.status, table.assigned_waiter_id || authUser.userId, table.assigned_waiter_name || authUser.displayName, table.seated_at_ms || now, now, restaurant.id, targetTableId)
            .run();
          await db
            .prepare("UPDATE restaurant_tables SET guest_count = 0, status = 'EMPTY', assigned_waiter_id = NULL, assigned_waiter_name = NULL, seated_at_ms = NULL, updated_at_ms = ? WHERE restaurant_id = ? AND table_id = ?")
            .bind(now, restaurant.id, tableId)
            .run();
        } else if (action === 'MERGE_TABLES') {
          const targetTableId = String(data.targetTableId || '').trim();
          const target = await db
            .prepare('SELECT * FROM restaurant_tables WHERE restaurant_id = ? AND table_id = ?')
            .bind(restaurant.id, targetTableId)
            .first();
          if (!target || targetTableId === tableId) {
            return json({ error: 'INVALID_MERGE_TARGET' }, 400);
          }
          await db
            .prepare("UPDATE order_lines SET table_id = ? WHERE restaurant_id = ? AND table_id = ? AND status != 'CANCELLED'")
            .bind(targetTableId, restaurant.id, tableId)
            .run();
          await db
            .prepare(
              `UPDATE restaurant_tables
               SET guest_count = guest_count + ?, status = CASE WHEN status = 'EMPTY' THEN 'SEATED' ELSE status END, updated_at_ms = ?
               WHERE restaurant_id = ? AND table_id = ?`
            )
            .bind(table.guest_count, now, restaurant.id, targetTableId)
            .run();
          await db
            .prepare("UPDATE restaurant_tables SET guest_count = 0, status = 'EMPTY', assigned_waiter_id = NULL, assigned_waiter_name = NULL, seated_at_ms = NULL, updated_at_ms = ? WHERE restaurant_id = ? AND table_id = ?")
            .bind(now, restaurant.id, tableId)
            .run();
        } else if (action === 'MARK_BILL_PENDING') {
          await db
            .prepare("UPDATE restaurant_tables SET status = 'BILL_PENDING', updated_at_ms = ? WHERE restaurant_id = ? AND table_id = ?")
            .bind(now, restaurant.id, tableId)
            .run();
        } else {
          return json({ error: 'UNSUPPORTED_ACTION' }, 400);
        }

        const tables = await buildTableRows(db, restaurant, now);
        const payload = { restaurantId: restaurant.id, tables };
        await saveIdempotency(db, `tableAction:${restaurant.id}:${tableId}`, idempotencyKey, idem.requestHash, 200, payload, now);
        return json(payload);
      }

      // GET /menu
      if (method === 'GET' && subPath === 'menu') {
        const itemsRes = await db
          .prepare('SELECT * FROM menu_items WHERE restaurant_id = ? ORDER BY category ASC, name ASC')
          .bind(restaurant.id)
          .all();
        const modsRes = await db
          .prepare('SELECT * FROM menu_modifiers WHERE restaurant_id = ? ORDER BY group_name ASC, name ASC')
          .bind(restaurant.id)
          .all();
        return json({
          restaurantId: restaurant.id,
          items: (itemsRes.results || []).map((m) => ({
            id: m.item_id,
            name: m.name,
            category: m.category,
            station: m.station,
            pricePaise: m.price_paise,
            gstBps: m.gst_bps,
            isVeg: Boolean(m.is_veg),
            isJain: Boolean(m.is_jain),
            isFavorite: Boolean(m.is_favorite),
            isSoldOut: Boolean(m.is_sold_out),
            remainingQty: m.remaining_qty,
            returnAtLabel: m.return_at_label,
            prepMinutes: m.prep_minutes,
          })),
          modifiers: (modsRes.results || []).map((mod) => ({
            id: mod.modifier_id,
            name: mod.name,
            pricePaise: mod.price_paise,
            isSoldOut: Boolean(mod.is_sold_out),
            groupName: mod.group_name,
          })),
        });
      }

      // PATCH /menu/{itemId}/stock
      const stockMatch = subPath.match(/^menu\/([^/]+)\/stock$/);
      if (method === 'PATCH' && stockMatch) {
        if (!hasPermission(membership, 'MANAGE_STOCK')) {
          return json({ error: 'PERMISSION_DENIED', message: 'Menu stock updates require MANAGE_STOCK permission.' }, 403);
        }
        const itemId = decodeURIComponent(stockMatch[1]);
        const { data } = await readJsonBody(request);
        const isSoldOut = data.isSoldOut ? 1 : 0;
        const remainingQty = data.remainingQty == null ? null : Math.max(0, Math.trunc(Number(data.remainingQty)));
        const returnAtLabel = data.returnAtLabel || null;
        await db
          .prepare('UPDATE menu_items SET is_sold_out = ?, remaining_qty = ?, return_at_label = ?, updated_at_ms = ? WHERE restaurant_id = ? AND item_id = ?')
          .bind(isSoldOut, remainingQty, returnAtLabel, now, restaurant.id, itemId)
          .run();
        const item = await db
          .prepare('SELECT * FROM menu_items WHERE restaurant_id = ? AND item_id = ?')
          .bind(restaurant.id, itemId)
          .first();
        if (!item) return json({ error: 'MENU_ITEM_NOT_FOUND' }, 404);
        return json({
          id: item.item_id,
          isSoldOut: Boolean(item.is_sold_out),
          remainingQty: item.remaining_qty,
          returnAtLabel: item.return_at_label,
        });
      }

      // PATCH /menu/modifiers/{modId}/stock
      const modStockMatch = subPath.match(/^menu\/modifiers\/([^/]+)\/stock$/);
      if (method === 'PATCH' && modStockMatch) {
        if (!hasPermission(membership, 'MANAGE_STOCK')) {
          return json({ error: 'PERMISSION_DENIED', message: 'Modifier updates require MANAGE_STOCK permission.' }, 403);
        }
        const modId = decodeURIComponent(modStockMatch[1]);
        const { data } = await readJsonBody(request);
        await db
          .prepare('UPDATE menu_modifiers SET is_sold_out = ? WHERE restaurant_id = ? AND modifier_id = ?')
          .bind(data.isSoldOut ? 1 : 0, restaurant.id, modId)
          .run();
        return json({ id: modId, isSoldOut: Boolean(data.isSoldOut) });
      }

      // POST /menu/restore-all
      if (method === 'POST' && subPath === 'menu/restore-all') {
        if (!hasPermission(membership, 'MANAGE_STOCK')) {
          return json({ error: 'PERMISSION_DENIED' }, 403);
        }
        await db
          .prepare('UPDATE menu_items SET is_sold_out = 0, remaining_qty = NULL, return_at_label = NULL, updated_at_ms = ? WHERE restaurant_id = ?')
          .bind(now, restaurant.id)
          .run();
        await db
          .prepare('UPDATE menu_modifiers SET is_sold_out = 0 WHERE restaurant_id = ?')
          .bind(restaurant.id)
          .run();
        return json({ restored: true });
      }

      // GET /orders
      if (method === 'GET' && subPath === 'orders') {
        const res = await db
          .prepare("SELECT * FROM order_lines WHERE restaurant_id = ? AND status != 'CANCELLED' ORDER BY created_at_ms ASC")
          .bind(restaurant.id)
          .all();
        return json({
          restaurantId: restaurant.id,
          orders: (res.results || []).map((o) => ({
            id: o.line_id,
            tableId: o.table_id,
            menuItemId: o.menu_item_id,
            itemName: o.item_name,
            station: o.station,
            course: o.course,
            seatNumber: o.seat_number,
            quantity: o.quantity,
            unitPricePaise: o.unit_price_paise,
            gstBps: o.gst_bps,
            modifiersSummary: parseJsonSafe(o.modifiers_json, []).join(', '),
            notes: o.notes,
            status: o.status,
            createdAtMillis: o.created_at_ms,
            firedAtMillis: o.fired_at_ms,
            readyAtMillis: o.ready_at_ms,
            servedAtMillis: o.served_at_ms,
          })),
        });
      }

      // POST /tables/{tableId}/orders
      const submitOrderMatch = subPath.match(/^tables\/([^/]+)\/orders$/);
      if (method === 'POST' && submitOrderMatch) {
        const tableId = decodeURIComponent(submitOrderMatch[1]);
        const { raw, data } = await readJsonBody(request);
        const idem = await checkIdempotency(db, `submitOrder:${restaurant.id}:${tableId}`, idempotencyKey, raw);
        if (idem.hit) return idem.response;

        const table = await db
          .prepare('SELECT * FROM restaurant_tables WHERE restaurant_id = ? AND table_id = ?')
          .bind(restaurant.id, tableId)
          .first();
        if (!table) return json({ error: 'TABLE_NOT_FOUND' }, 404);

        const itemsInput = Array.isArray(data.items) ? data.items : [];
        if (itemsInput.length === 0) return json({ error: 'EMPTY_ORDER' }, 400);
        const holdOnSubmit = Boolean(data.holdOnSubmit);
        const targetStatus = holdOnSubmit ? 'HELD' : 'RECEIVED';

        const createdIds = [];
        for (const entry of itemsInput) {
          const menuItem = await db
            .prepare('SELECT * FROM menu_items WHERE restaurant_id = ? AND item_id = ?')
            .bind(restaurant.id, String(entry.menuItemId || ''))
            .first();
          if (!menuItem) return json({ error: 'MENU_ITEM_NOT_FOUND' }, 404);
          const qty = Math.max(1, Math.trunc(Number(entry.quantity) || 1));
          if (menuItem.is_sold_out) {
            return json({ error: 'ITEM_SOLD_OUT', message: `${menuItem.name} is currently sold out.` }, 409);
          }
          if (menuItem.remaining_qty != null && Number(menuItem.remaining_qty) < qty) {
            return json({ error: 'INSUFFICIENT_STOCK', message: `Only ${menuItem.remaining_qty}x ${menuItem.name} left.` }, 409);
          }

          const lineId = `ord_${randomTokenHex(8)}`;
          const modifierNames = Array.isArray(entry.modifiers) ? entry.modifiers : [];
          let modifierExtraPaise = 0;
          if (modifierNames.length > 0) {
            const modRows = await db
              .prepare('SELECT name, price_paise FROM menu_modifiers WHERE restaurant_id = ?')
              .bind(restaurant.id)
              .all();
            const modMap = new Map((modRows.results || []).map((m) => [m.name, Number(m.price_paise || 0)]));
            for (const mn of modifierNames) {
              modifierExtraPaise += modMap.get(mn) || 0;
            }
          }
          const unitPricePaise = Number(menuItem.price_paise) + modifierExtraPaise;

          await db
            .prepare(
              `INSERT INTO order_lines (restaurant_id, line_id, table_id, menu_item_id, item_name, station, course, seat_number, quantity, unit_price_paise, gst_bps, modifiers_json, notes, status, created_at_ms, fired_at_ms)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
            )
            .bind(
              restaurant.id,
              lineId,
              tableId,
              menuItem.item_id,
              menuItem.name,
              menuItem.station,
              String(entry.course || 'MAIN'),
              Math.max(1, Math.trunc(Number(entry.seatNumber) || 1)),
              qty,
              unitPricePaise,
              menuItem.gst_bps,
              JSON.stringify(modifierNames),
              String(entry.notes || ''),
              targetStatus,
              now,
              holdOnSubmit ? null : now
            )
            .run();

          if (menuItem.remaining_qty != null) {
            const nextQty = Math.max(0, Number(menuItem.remaining_qty) - qty);
            await db
              .prepare('UPDATE menu_items SET remaining_qty = ?, is_sold_out = ?, updated_at_ms = ? WHERE restaurant_id = ? AND item_id = ?')
              .bind(nextQty, nextQty === 0 ? 1 : 0, now, restaurant.id, menuItem.item_id)
              .run();
          }
          createdIds.push(lineId);
        }

        await db
          .prepare(
            `UPDATE restaurant_tables
             SET guest_count = CASE WHEN guest_count = 0 THEN ? ELSE guest_count END,
                 assigned_waiter_id = COALESCE(assigned_waiter_id, ?),
                 assigned_waiter_name = COALESCE(assigned_waiter_name, ?),
                 seated_at_ms = COALESCE(seated_at_ms, ?),
                 status = CASE WHEN status = 'EMPTY' THEN 'SEATED' ELSE status END,
                 updated_at_ms = ?
             WHERE restaurant_id = ? AND table_id = ?`
          )
          .bind(Math.max(1, Math.trunc(Number(data.guestCount) || 2)), authUser.userId, authUser.displayName, now, now, restaurant.id, tableId)
          .run();

        const payload = { orderLineIds: createdIds, status: targetStatus };
        await saveIdempotency(db, `submitOrder:${restaurant.id}:${tableId}`, idempotencyKey, idem.requestHash, 200, payload, now);
        return json(payload);
      }

      // POST /tables/{tableId}/orders/fire-course
      const fireCourseMatch = subPath.match(/^tables\/([^/]+)\/orders\/fire-course$/);
      if (method === 'POST' && fireCourseMatch) {
        const tableId = decodeURIComponent(fireCourseMatch[1]);
        const { data } = await readJsonBody(request);
        const course = String(data.course || '').toUpperCase();
        const res = await db
          .prepare("UPDATE order_lines SET status = 'RECEIVED', fired_at_ms = ? WHERE restaurant_id = ? AND table_id = ? AND course = ? AND status = 'HELD'")
          .bind(now, restaurant.id, tableId, course)
          .run();
        return json({ firedCount: res.meta?.changes || 0, course });
      }

      // PATCH /orders/items/{lineId}/status — strict Waiter vs Kitchen role enforcement
      const lineStatusMatch = subPath.match(/^orders\/items\/([^/]+)\/status$/);
      if (method === 'PATCH' && lineStatusMatch) {
        const lineId = decodeURIComponent(lineStatusMatch[1]);
        const { data } = await readJsonBody(request);
        const nextStatus = String(data.status || '').toUpperCase();
        const line = await db
          .prepare('SELECT * FROM order_lines WHERE restaurant_id = ? AND line_id = ?')
          .bind(restaurant.id, lineId)
          .first();
        if (!line) return json({ error: 'ORDER_LINE_NOT_FOUND' }, 404);

        const isKitchenRole = membership.role === 'kitchen' || membership.role === 'owner' || membership.role === 'manager';
        const isWaiterTransition =
          (line.status === 'HELD' && nextStatus === 'RECEIVED') ||
          (line.status === 'READY' && nextStatus === 'SERVED') ||
          (line.status === nextStatus);

        if (!isWaiterTransition && !isKitchenRole) {
          return json({
            error: 'KITCHEN_PREP_FORBIDDEN',
            message: 'Kitchen preparation transitions (Cooking / Ready) belong to Acropin Kitchen.',
          }, 403);
        }

        if (nextStatus === 'RECEIVED') {
          await db
            .prepare('UPDATE order_lines SET status = ?, fired_at_ms = COALESCE(fired_at_ms, ?) WHERE restaurant_id = ? AND line_id = ?')
            .bind(nextStatus, now, restaurant.id, lineId)
            .run();
        } else if (nextStatus === 'SERVED') {
          await db
            .prepare('UPDATE order_lines SET status = ?, served_at_ms = ? WHERE restaurant_id = ? AND line_id = ?')
            .bind(nextStatus, now, restaurant.id, lineId)
            .run();
        } else {
          await db
            .prepare('UPDATE order_lines SET status = ? WHERE restaurant_id = ? AND line_id = ?')
            .bind(nextStatus, restaurant.id, lineId)
            .run();
        }
        return json({ id: lineId, status: nextStatus });
      }

      // POST /orders/items/{lineId}/cancel
      const cancelMatch = subPath.match(/^orders\/items\/([^/]+)\/cancel$/);
      if (method === 'POST' && cancelMatch) {
        const lineId = decodeURIComponent(cancelMatch[1]);
        const { raw, data } = await readJsonBody(request);
        const idem = await checkIdempotency(db, `cancel:${restaurant.id}:${lineId}`, idempotencyKey, raw);
        if (idem.hit) return idem.response;

        const line = await db
          .prepare('SELECT * FROM order_lines WHERE restaurant_id = ? AND line_id = ?')
          .bind(restaurant.id, lineId)
          .first();
        if (!line || line.status === 'CANCELLED') {
          return json({ error: 'ORDER_LINE_NOT_FOUND' }, 404);
        }

        const isStartedInKitchen = line.status === 'COOKING' || line.status === 'READY' || line.status === 'SERVED';
        if (isStartedInKitchen && !hasPermission(membership, 'CANCEL_COOKED')) {
          return json({
            error: 'CANCEL_APPROVAL_REQUIRED',
            message: 'Cancelling started or ready dishes requires Manager/Owner permission.',
          }, 403);
        }

        const reason = String(data.reason || 'Guest requested change').trim();
        const wastagePaise = isStartedInKitchen ? Number(line.unit_price_paise) * Number(line.quantity) : 0;

        await db
          .prepare("UPDATE order_lines SET status = 'CANCELLED', cancelled_by = ?, cancel_reason = ? WHERE restaurant_id = ? AND line_id = ?")
          .bind(authUser.displayName, reason, restaurant.id, lineId)
          .run();

        const logId = `can_${randomTokenHex(8)}`;
        await db
          .prepare(
            `INSERT INTO cancellation_logs (restaurant_id, log_id, table_id, item_name, quantity, wastage_cost_paise, reason, approved_by, cancelled_at_ms)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)`
          )
          .bind(restaurant.id, logId, line.table_id, line.item_name, line.quantity, wastagePaise, reason, authUser.displayName, now)
          .run();

        const payload = { cancelled: true, lineId, wastageCostPaise: wastagePaise };
        await saveIdempotency(db, `cancel:${restaurant.id}:${lineId}`, idempotencyKey, idem.requestHash, 200, payload, now);
        return json(payload);
      }

      // GET /qr-inbox
      if (method === 'GET' && subPath === 'qr-inbox') {
        const res = await db
          .prepare("SELECT * FROM qr_orders WHERE restaurant_id = ? AND status = 'PENDING' ORDER BY received_at_ms ASC")
          .bind(restaurant.id)
          .all();
        return json({
          restaurantId: restaurant.id,
          qrOrders: (res.results || []).map((q) => ({
            id: q.qr_order_id,
            tableId: q.table_id,
            guestLabel: q.guest_label,
            itemsSummary: q.items_summary,
            itemsJson: q.items_json,
            totalAmountPaise: q.total_amount_paise,
            notes: q.notes,
            status: q.status,
            receivedAtMillis: q.received_at_ms,
          })),
        });
      }

      // POST /qr-inbox/{qrOrderId}/approve
      const qrApproveMatch = subPath.match(/^qr-inbox\/([^/]+)\/approve$/);
      if (method === 'POST' && qrApproveMatch) {
        const qrOrderId = decodeURIComponent(qrApproveMatch[1]);
        const { raw, data } = await readJsonBody(request);
        const idem = await checkIdempotency(db, `qrApprove:${restaurant.id}:${qrOrderId}`, idempotencyKey, raw);
        if (idem.hit) return idem.response;

        const qr = await db
          .prepare('SELECT * FROM qr_orders WHERE restaurant_id = ? AND qr_order_id = ?')
          .bind(restaurant.id, qrOrderId)
          .first();
        if (!qr) return json({ error: 'QR_ORDER_NOT_FOUND' }, 404);
        if (qr.status !== 'PENDING') {
          return json({ error: 'QR_ORDER_ALREADY_PROCESSED' }, 409);
        }

        const editedNotes = String(data.editedNotes ?? qr.notes ?? '');
        const claim = await db
          .prepare("UPDATE qr_orders SET status = 'ACCEPTED', notes = ? WHERE restaurant_id = ? AND qr_order_id = ? AND status = 'PENDING'")
          .bind(editedNotes, restaurant.id, qrOrderId)
          .run();
        if (!claim.meta || claim.meta.changes === 0) {
          return json({ error: 'QR_ORDER_ALREADY_PROCESSED' }, 409);
        }

        const parsedItems = parseJsonSafe(qr.items_json, []);
        const itemsToInsert = parsedItems.length > 0 ? parsedItems : [
          {
            menuItemId: 'qr_bundle',
            itemName: qr.items_summary,
            station: 'GRILL',
            course: 'MAIN',
            quantity: 1,
            unitPricePaise: qr.total_amount_paise,
            gstBps: 500,
          },
        ];

        for (const item of itemsToInsert) {
          await db
            .prepare(
              `INSERT INTO order_lines (restaurant_id, line_id, table_id, menu_item_id, item_name, station, course, seat_number, quantity, unit_price_paise, gst_bps, modifiers_json, notes, status, created_at_ms, fired_at_ms)
               VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, '[]', ?, 'RECEIVED', ?, ?)`
            )
            .bind(
              restaurant.id,
              `ord_qr_${randomTokenHex(6)}`,
              qr.table_id,
              String(item.menuItemId || 'qr_item'),
              String(item.itemName || qr.items_summary),
              String(item.station || 'GRILL'),
              String(item.course || 'MAIN'),
              Math.max(1, Math.trunc(Number(item.quantity) || 1)),
              Math.max(0, Math.trunc(Number(item.unitPricePaise) || 0)),
              Math.max(0, Math.trunc(Number(item.gstBps ?? 500))),
              editedNotes,
              now,
              now
            )
            .run();
        }

        await db
          .prepare("UPDATE restaurant_tables SET status = CASE WHEN status = 'EMPTY' THEN 'SEATED' ELSE status END, guest_count = CASE WHEN guest_count = 0 THEN 2 ELSE guest_count END, updated_at_ms = ? WHERE restaurant_id = ? AND table_id = ?")
          .bind(now, restaurant.id, qr.table_id)
          .run();

        const payload = { approved: true, qrOrderId };
        await saveIdempotency(db, `qrApprove:${restaurant.id}:${qrOrderId}`, idempotencyKey, idem.requestHash, 200, payload, now);
        return json(payload);
      }

      // POST /qr-inbox/{qrOrderId}/reject
      const qrRejectMatch = subPath.match(/^qr-inbox\/([^/]+)\/reject$/);
      if (method === 'POST' && qrRejectMatch) {
        const qrOrderId = decodeURIComponent(qrRejectMatch[1]);
        await db
          .prepare("UPDATE qr_orders SET status = 'REJECTED' WHERE restaurant_id = ? AND qr_order_id = ? AND status = 'PENDING'")
          .bind(restaurant.id, qrOrderId)
          .run();
        return json({ rejected: true, qrOrderId });
      }

      // GET /alerts
      if (method === 'GET' && subPath === 'alerts') {
        const res = await db
          .prepare('SELECT * FROM service_alerts WHERE restaurant_id = ? AND is_resolved = 0 ORDER BY created_at_ms DESC')
          .bind(restaurant.id)
          .all();
        return json({
          restaurantId: restaurant.id,
          alerts: (res.results || []).map((a) => ({
            id: a.alert_id,
            tableId: a.table_id,
            type: a.type,
            message: a.message,
            assignedWaiterName: a.assigned_waiter_name,
            escalatedTo: a.escalated_to,
            isAcknowledged: Boolean(a.is_acknowledged),
            isResolved: Boolean(a.is_resolved),
            createdAtMillis: a.created_at_ms,
          })),
        });
      }

      // POST /alerts/{alertId}/ack or /resolve
      const alertMatch = subPath.match(/^alerts\/([^/]+)\/(ack|resolve)$/);
      if (method === 'POST' && alertMatch) {
        const alertId = decodeURIComponent(alertMatch[1]);
        const op = alertMatch[2];
        if (op === 'ack') {
          await db
            .prepare('UPDATE service_alerts SET is_acknowledged = 1 WHERE restaurant_id = ? AND alert_id = ?')
            .bind(restaurant.id, alertId)
            .run();
        } else {
          await db
            .prepare('UPDATE service_alerts SET is_resolved = 1, is_acknowledged = 1 WHERE restaurant_id = ? AND alert_id = ?')
            .bind(restaurant.id, alertId)
            .run();
        }
        return json({ id: alertId, op, ok: true });
      }

      // POST /tables/{tableId}/bill/quote
      const billQuoteMatch = subPath.match(/^tables\/([^/]+)\/bill\/quote$/);
      if (method === 'POST' && billQuoteMatch) {
        const tableId = decodeURIComponent(billQuoteMatch[1]);
        const { data } = await readJsonBody(request);
        const linesRes = await db
          .prepare("SELECT * FROM order_lines WHERE restaurant_id = ? AND table_id = ? AND status != 'CANCELLED'")
          .bind(restaurant.id, tableId)
          .all();
        const activeLines = linesRes.results || [];
        const tipPaise = Math.max(0, Math.trunc(Number(data.voluntaryTipPaise) || 0));
        const splitMode = String(data.splitMode || 'EQUAL').toUpperCase();
        const splitCount = Math.max(1, Math.min(12, Math.trunc(Number(data.splitCount) || 1)));

        const totals = computeBillTotals({
          lines: activeLines,
          gstEnabled: Boolean(restaurant.gst_enabled),
          serviceChargeEnabled: Boolean(restaurant.service_charge_enabled),
          serviceChargeBps: Number(restaurant.service_charge_bps || 0),
          voluntaryTipPaise: tipPaise,
        });
        const splitParts =
          splitMode === 'BY_SEAT'
            ? allocateBySeatSplit({
                lines: activeLines,
                gstEnabled: Boolean(restaurant.gst_enabled),
                serviceChargeEnabled: Boolean(restaurant.service_charge_enabled),
                serviceChargeBps: Number(restaurant.service_charge_bps || 0),
              })
            : allocateEvenSplit(totals.totalBeforeTipPaise, splitCount);

        return json({
          restaurantId: restaurant.id,
          tableId,
          ...totals,
          splitMode,
          splitParts,
        });
      }

      // POST /tables/{tableId}/bill/settle
      const billSettleMatch = subPath.match(/^tables\/([^/]+)\/bill\/settle$/);
      if (method === 'POST' && billSettleMatch) {
        if (membership.role === 'waiter') {
          return json(
            {
              error: 'WAITER_SETTLEMENT_FORBIDDEN',
              message: 'Waiter accounts cannot record bill settlement. Owner or Cashier completes settlement.',
            },
            403
          );
        }
        const tableId = decodeURIComponent(billSettleMatch[1]);
        const { raw, data } = await readJsonBody(request);
        const idem = await checkIdempotency(db, `settle:${restaurant.id}:${tableId}`, idempotencyKey, raw);
        if (idem.hit) return idem.response;

        const linesRes = await db
          .prepare("SELECT * FROM order_lines WHERE restaurant_id = ? AND table_id = ? AND status != 'CANCELLED'")
          .bind(restaurant.id, tableId)
          .all();
        const activeLines = linesRes.results || [];
        if (activeLines.length === 0) {
          return json({ error: 'NO_ACTIVE_ORDER_LINES', message: 'Cannot settle an empty table.' }, 409);
        }

        const tipPaise = Math.max(0, Math.trunc(Number(data.voluntaryTipPaise) || 0));
        const totals = computeBillTotals({
          lines: activeLines,
          gstEnabled: Boolean(restaurant.gst_enabled),
          serviceChargeEnabled: Boolean(restaurant.service_charge_enabled),
          serviceChargeBps: Number(restaurant.service_charge_bps || 0),
          voluntaryTipPaise: tipPaise,
        });

        const settlementId = `stl_${randomTokenHex(10)}`;
        const splitMode = String(data.splitMode || 'FULL');
        const splitParts = Array.isArray(data.splitParts) ? data.splitParts : [{ label: 'Full Bill', amountPaise: totals.totalBeforeTipPaise }];
        const paymentMethod = String(data.paymentMethod || 'UPI');

        await db
          .prepare(
            `INSERT INTO bill_settlements
             (restaurant_id, settlement_id, table_id, split_mode, split_parts_json, subtotal_paise, gst_paise, service_charge_paise, voluntary_tip_paise, total_paid_paise, payment_method, settled_by_user_id, settled_at_ms)
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`
          )
          .bind(
            restaurant.id,
            settlementId,
            tableId,
            splitMode,
            JSON.stringify(splitParts),
            totals.subtotalPaise,
            totals.gstPaise,
            totals.serviceChargePaise,
            totals.voluntaryTipPaise,
            totals.totalWithTipPaise,
            paymentMethod,
            authUser.userId,
            now
          )
          .run();

        // Clear active lines and reset table cleanly after durable settlement insert
        await db
          .prepare("UPDATE order_lines SET status = 'SERVED' WHERE restaurant_id = ? AND table_id = ? AND status != 'CANCELLED'")
          .bind(restaurant.id, tableId)
          .run();
        await db
          .prepare("DELETE FROM order_lines WHERE restaurant_id = ? AND table_id = ?")
          .bind(restaurant.id, tableId)
          .run();
        await db
          .prepare("UPDATE service_alerts SET is_resolved = 1, is_acknowledged = 1 WHERE restaurant_id = ? AND table_id = ? AND is_resolved = 0")
          .bind(restaurant.id, tableId)
          .run();
        await db
          .prepare("UPDATE restaurant_tables SET status = 'EMPTY', guest_count = 0, assigned_waiter_id = NULL, assigned_waiter_name = NULL, seated_at_ms = NULL, updated_at_ms = ? WHERE restaurant_id = ? AND table_id = ?")
          .bind(now, restaurant.id, tableId)
          .run();

        const payload = {
          settled: true,
          settlementId,
          restaurantId: restaurant.id,
          tableId,
          ...totals,
          paymentMethod,
          settledAtMillis: now,
        };
        await saveIdempotency(db, `settle:${restaurant.id}:${tableId}`, idempotencyKey, idem.requestHash, 200, payload, now);
        return json(payload);
      }

      // GET /reports
      if (method === 'GET' && subPath === 'reports') {
        const settlementsRes = await db
          .prepare('SELECT * FROM bill_settlements WHERE restaurant_id = ? ORDER BY settled_at_ms DESC LIMIT 100')
          .bind(restaurant.id)
          .all();
        const cancellationsRes = await db
          .prepare('SELECT * FROM cancellation_logs WHERE restaurant_id = ? ORDER BY cancelled_at_ms DESC LIMIT 100')
          .bind(restaurant.id)
          .all();
        return json({
          restaurantId: restaurant.id,
          settlements: (settlementsRes.results || []).map((s) => ({
            id: s.settlement_id,
            tableId: s.table_id,
            splitSummary: `${s.split_mode} (${parseJsonSafe(s.split_parts_json, []).length} part(s))`,
            subtotalPaise: s.subtotal_paise,
            gstPaise: s.gst_paise,
            serviceChargePaise: s.service_charge_paise,
            voluntaryTipPaise: s.voluntary_tip_paise,
            totalPaidPaise: s.total_paid_paise,
            paymentMethod: s.payment_method,
            settledAtMillis: s.settled_at_ms,
          })),
          cancellations: (cancellationsRes.results || []).map((c) => ({
            id: c.log_id,
            tableId: c.table_id,
            itemName: c.item_name,
            quantity: c.quantity,
            wastageCostPaise: c.wastage_cost_paise,
            reason: c.reason,
            approvedBy: c.approved_by,
            cancelledAtMillis: c.cancelled_at_ms,
          })),
        });
      }

      return json({ error: 'NOT_FOUND' }, 404);
    },
  };
}

export default createWorkerHandler();

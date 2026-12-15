# Acropin Restro Waiter — Pilot Deployment Runbook

## 1. Required Runtime Secrets (AI Studio Secrets Panel / `.env`)
Configure the following keys in the **Secrets panel in AI Studio** (or `.env` for local CI) — never commit secrets to source control:

- `RESTRO_API_BASE_URL` — Base HTTPS URL of the deployed Cloudflare Worker (for example `https://waiter-api.acropin.com`).
- `CUSTOMER_WEB_ORIGIN` — Public customer menu origin used to resolve `/browse/{restaurant}#t={opaque-token}` QR URLs (for example `https://order.servedesk.app`).
- `RESTRO_APP_LINK_HOST` — HTTPS host embedded in `AndroidManifest.xml` App Links for `/staff/join/waiter#<token>`.
- `GOOGLE_WEB_CLIENT_ID` — Google Cloud OAuth 2.0 Web Client ID used by Credential Manager (`GetSignInWithGoogleOption`) and verified by the Worker.

## 2. Backend Provisioning (Cloudflare Workers + D1)
1. Create a D1 database and update `database_id` in `backend/restro-pwa-waiter/wrangler.toml`:
   ```bash
   cd backend/restro-pwa-waiter
   npx wrangler d1 create restro-waiter-db
   ```
2. Set `CUSTOMER_WEB_ORIGIN`, `INVITE_APP_LINK_HOST`, `GOOGLE_CLIENT_ID`, and `APP_LINKS_SHA256` (signing certificate SHA-256 fingerprint for `com.aistudio.servedesk.wtqrk`) in `wrangler.toml` or via Wrangler secrets:
   ```bash
   npx wrangler secret put GOOGLE_CLIENT_ID
   ```
3. Apply the SQL schema migration (`migrations/0001_waiter_pilot.sql`):
   ```bash
   npm run migrate:remote
   ```
4. Verify backend tests and deploy the Worker:
   ```bash
   npm test
   npm run deploy
   ```

## 3. Android App Links (`assetlinks.json`)
- The Worker serves `/.well-known/assetlinks.json` for package `com.aistudio.servedesk.wtqrk` using `APP_LINKS_SHA256`.
- Confirm `https://<RESTRO_APP_LINK_HOST>/.well-known/assetlinks.json` returns `200 OK` with your release/debug signing SHA-256 before distributing the APK.
- Invite deep links follow `https://<RESTRO_APP_LINK_HOST>/staff/join/waiter#<token>`, and waiters can also paste the invite link directly on the sign-in screen.

## 4. Pilot Smoke-Test Checklist
1. **Owner Setup**: Verify owner can view/rotate table menu tokens (`POST /api/staff/restaurants/:id/tables/:tableId/menu-token/rotate`) and issue a waiter invite link (`https://<host>/staff/join/waiter#<token>`).
2. **Waiter Onboarding**: Open the invite link on a fresh Waiter APK install, sign in with Google, verify automatic restaurant assignment and `GET /api/staff/restaurants/:id/tables` load.
3. **Floor & Order Lifecycle**: Seat a table (`SEAT_TABLE`), submit fired + held items (`POST /orders`), fire a held course (`POST /courses/fire`), confirm Kitchen advances `COOKING -> READY`, and Waiter marks `SERVED`.
4. **Menu Stock & QR Orders**: Confirm `canManageStock` permits toggling dish/modifier stock and stock updates propagate immediately; approve/reject an incoming QR order from the QR Inbox.
5. **Billing & 10s Checkout Approval QR**: Request `POST /bill/quote` and `POST /bill/settle` with exact paise totals (GST enabled, service charge OFF by default and never GST-taxed); open `Show Checkout Approval QR`, verify 10-second `SD1.` ES256 proof countdown and automatic clearing on background (`ON_PAUSE`/`ON_STOP`) and sign-out.
6. **Zero-Trust & Revocation**: Revoke waiter membership on the server and verify next poll/action immediately wipes local Room tables, orders, proofs, and returns to the sign-in gate.

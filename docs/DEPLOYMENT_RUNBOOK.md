# Acropin Restro Waiter pilot

## Shared deployment

Use the Restro Worker in Acropin/restro-pwa on the same D1 database as Owner, Kitchen and the customer menu. The backend/restro-pwa-waiter directory is an independent prototype. Its tests do not establish compatibility with Restro. Running its provisioning instructions would create a separate set of accounts and orders.

1. On the designated Restro account, verify the database ID and R2 binding before applying Restro migrations in order through 0007_waiter_active.sql. Follow restro-pwa/docs/staff-onboarding.md for the owner token, Kitchen, cash PIN and shared Worker. Never put a restaurant administration key or an image service credential in the APK.
2. Register the installed Android package com.aistudio.servedesk.wtqrk and its signing certificate SHA-1 with the Google project. Use the Google **web** client ID as both GOOGLE_WEB_CLIENT_ID and the Worker's STAFF_GOOGLE_CLIENT_ID. Staff must use the invited account.
3. Set the four public Android build values below in the environment or the ignored project .env. Rebuild after changes. No private credentials belong in these values.

| Android setting | Required value |
|---|---|
| RESTRO_API_BASE_URL | HTTPS Restro origin used by Owner and Kitchen, without /api |
| CUSTOMER_WEB_ORIGIN | HTTPS customer origin serving /browse/{slug} |
| RESTRO_APP_LINK_HOST | Hostname only from the Worker's STAFF_INVITE_ORIGIN |
| GOOGLE_WEB_CLIENT_ID | Shared web OAuth audience |

4. Use JDK 21 and the Android SDK platform specified by app/build.gradle.kts. Run the following from this checkout.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

Run npm run lint and npm run check:cloudflare in restro-pwa with its local prerequisites. The Worker rehearsal uses synthetic staff sessions. It checks cross-restaurant and role denial, invitation acceptance, order replay, service, revocation and library URL propagation. It cannot validate Google credentials or Android intent resolution.

5. For release set KEYSTORE_PATH to an absolute file path, STORE_PASSWORD, KEY_PASSWORD and KEY_ALIAS (default upload) in the build environment. Keep the signing key stable and increment versionCode for updates. Run ./gradlew :app:assembleRelease :app:bundleRelease or use the manual signed CI workflow with KEYSTORE_BASE64 instead of KEYSTORE_PATH. CI prepares artifacts only. Distribute the signed APK over HTTPS or use the AAB for Play.
6. Set WAITER_APK_URL, WAITER_PACKAGE_NAME and WAITER_SIGNING_SHA256 on the shared Worker. Use the installed signing certificate fingerprint, including the Play app signing key when applicable. Verify the invite host serves /.well-known/assetlinks.json over HTTPS with both Kitchen and Waiter entries. Retain existing domain associations.

## Device acceptance

1. From Owner → Manage Staff send separate Waiter and Kitchen invites. Open the Waiter link on Android. After installation, reopen the original link in the system browser or paste it into Waiter. Never paste the fragment into logs. Verify wrong Google account, wrong role and expired links are refused.
2. Verify the waiter sees only authorized restaurants. Switch between two memberships and check the floor, cart, QR and photos. Publish one shared library photo and one custom menu photo from Owner. Compare the images on Waiter and the customer menu.
3. Seat a table, submit a dish with an add-on and retry after a simulated lost response. Check one unpaid order in Owner and one ticket in Kitchen. Advance to Preparing and Ready. Verify the alert, acknowledge it and serve the dish. Check Owner still shows the correct payment state.
4. Scan the table menu QR with a second device. Submit a guest cash order. Verify the read-only inbox, owner approval, kitchen progression and guest status. Ensure another restaurant cannot read it. Check rotation invalidates the old QR.
5. Remove membership in Owner while Waiter is open. Verify access ends, local data disappears, and another authorized restaurant remains available. Repeat offline and reconnect. Verify the signed APK installs over the prior version.

## Limits and rollback

The shared server enables seating, ordering, serving ready lines, read-only QR tracking and ready alerts. Guest approval, payment and stock administration remain outside the waiter role. Course holds, cancellations, move/merge, split settlement, device checkout proofs and waiter reports are unavailable. Use Owner for payment. Do not enable client flags to bypass missing server support.

If checks fail, pause distribution, restore the previous Worker and compatible app, and leave the additive migrations and existing orders intact. Revoke affected memberships via Owner. A rollback cannot retract an APK already installed.

## Evidence and remaining checks

| Area | Local evidence | Required in the target environment |
|---|---|---|
| Session and invitations | HttpRestroStaffApiContractTest uses a loopback HTTP server. RestroWaiterWorkflowTest exercises the app with simulated Google and staff services. The Worker rehearsal uses seeded sessions and real invite handlers. | Test Google Credential Manager with installed signing keys, WhatsApp links, wrong accounts and a second restaurant. |
| Owner and floor | restro-pwa/scripts/cloudflare-smoke.mjs covers the real local D1 and Worker routes, including tenant denial, QR rotation, simultaneous order retries, read-only guest orders and revocation. | Test an Owner handset and two simultaneous waiter handsets. Check foreground reconnect after Wi-Fi changes. |
| Kitchen and guest | The Worker rehearsal checks a guest order and a waiter ticket, role-filtered events, kitchen preparation, alerts and service. Chromium covers guest QR checkout. | Check a physical camera scan, kitchen tablet, foreground ready alert and final guest status on different devices. |
| Food images | The rehearsal saves a fixture HTTPS image URL through the owner menu endpoint and compares Waiter and customer results. | Check a real approved preview, a restaurant-specific photo and unavailable images. Confirm CDN caching separately. |
| Accounting | A waiter order starts as cash due. Owner cash verification uses a separate PIN and permission. | Reconcile real cash and closing totals with Owner. Live payments were outside local testing. |

A passing test against a simulated capability such as split bills does not enable that capability on the shared Worker. No load or free-tier capacity guarantee follows from the functional tests.

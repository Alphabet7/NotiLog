# Voltwatch

Watches four CNHL batteries at the **Canadian warehouse only** and notifies the owner **only when one is on sale**.

## Where it came from
Built with Claude on 2026-12-19 as `ca.voltwatch` 1.0. That chat was deleted and the source was never in GitHub, so on
2027-01-01 the source here was rebuilt from the installed APK: same layout, colors, text, alert rules and server.
Changes made then: package `com.prabhjot.voltwatch` (the old signing key isn't available, so this can't update the old app
in place), in-app updates, back gesture, status bar icons that stay readable when the phone is in light mode.

## How it works
1. **Server**: a Cloudflare Worker on the owner's account, `voltwatch-ca-4b72`, checks CNHL once a day, tries cart
   quantities for multi-buy discounts, and keeps the price history.
   **Its source is NOT in this repo.** It only exists in the Cloudflare dashboard (Workers & Pages). Copy it here when possible.
2. **App**: reads the server's `/v1` feed daily or weekly (JobScheduler, survives a reboot) and on "Sync now".

### Feed (`GET /v1`), prices in CAD cents
`{"currency":"CAD","rows":[{id, at, price, ref, median, stock, checks, points:[{d, price, fx}], offers:[{n, total, pct, variant?}], best:{...}|missing, error?}]}`
- `id` store variant id; `at` time of the check (ms); `d` epoch day; `fx` USD to CAD rate that day.
- `ref` price a discount is measured against, adjusted for currency; `best` best offer, missing when there is no sale.
- `checks` how many of the 4 cart quantities were verified.

## Rules the owner cares about
- Canadian warehouse and CAD only. Anything else is rejected, never shown.
- A notification means a sale. No sale, sold out, failed sync or unverified price: stay silent.
- One notification per sale, again only if the discount or quantity changes. It clears itself when the sale ends.
- Any discount counts; stronger buzz at 10, 20, 30, 40 and 50%.

Adding a battery means changing the server too, not only `packs` in `Monitor.kt`.

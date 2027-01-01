# Voltwatch server

Cloudflare Worker `voltwatch-ca-4b72` on the owner's account. `watch.mjs` is an exact copy of the live code, saved 2027-01-01.
It uses no passwords, API keys or secrets. The app that reads it is in `apps/voltwatch`.

## What a check does
1. Reads the CAD exchange rate CNHL is using, and refuses to continue if the shop isn't in CAD.
2. Reads each battery, accepting only the exact `CA` warehouse variant and SKU.
3. Adds 1, 2, 3 and 4 of it to a throwaway cart and reads the total. **This is how it finds sales that product pages don't show**
   (New Year 2027: page said $160.70, cart gave 8% off). `checks` in the feed counts how many of the 4 worked.
4. Compares with the list price, the starting price (`base`, adjusted for currency) and the 90-day median, then saves the feed.

Runs are skipped when the last check is under 20 hours old and complete. If one battery fails, its last good data is kept with an `error`.

## Adding a battery
Add `id`, `slug`, `sku` and `base` (today's normal CAD price in cents, converted to a rate of 1.4711052) to `packs` here,
add the matching entry to `packs` in `apps/voltwatch/.../Monitor.kt`, deploy this, then release the app.

## Price history backup
`.github/workflows/voltwatch-backup.yml` saves the feed, with up to a year of prices, to `feed.json` on the branch `voltwatch-history` every Monday.
It refuses to overwrite the backup with an empty or broken feed.

## Rebuilding from nothing
1. `npx wrangler login`, then `npx wrangler kv namespace create HISTORY` and put the new id in `wrangler.jsonc`.
2. Restore the history: `npx wrangler kv key put --remote --namespace-id <id> feed --path feed.json` (file from the `voltwatch-history` branch).
3. `npx wrangler deploy` from this folder. Check `/v1` answers.
4. If the web address changed, update `FEED` in `Monitor.kt`.

# SeatRush administration

[Desktop overview](admin.jpg) · [Phone layout](admin-mobile.jpg)

## Access

Run the [local setup](../README.md). Open [Admin](http://127.0.0.1:5173/admin) and sign in with a demo account. The Windows API script generates a private key in the ignored file `.local/admin-key`. Use its contents in the admin prompt. Keep the file private. The gate scanner has a different key.

For other setups, supply a random `SEATRUSH_ADMIN_KEY` to the API, for example with `openssl rand -hex 32`. The server rejects missing keys, values under 32 characters and reuse of the gate key. Keep this value out of frontend builds. Reloading or choosing **Lock admin** clears the in-memory key. Sign out of the underlying SeatRush account separately on shared devices.

## Manage events

1. Select **New event**. Enter event details, select cover art and save a draft.
2. Select **Add show**. Choose a venue, future time in India, language, format and base price. General admission supports 1–2,000 places. Reserved shows use the 80-seat layout. The higher tiers add ₹50 and ₹100.
3. Select **Publish event**. Discovery lists published shows in the next 30 days. Preview a listed show with the external link beside it.
4. To change a time, venue or price, remove the unused show and schedule its replacement. Each venue represents a single auditorium. The scheduler rejects overlaps, including time reserved by drafts and archived events. Removing a show frees its time. Only future shows with no reservation history can be removed.
5. Archive an event to hide it from discovery and close new sales. Unexpired holds and valid tickets for upcoming or running shows block archiving. Publish again after scheduling a future performance.

Scheduling locks duration. The first reservation locks the title and category. Cover art and descriptive text remain editable. Each save increments the event revision. Concurrent edits must reopen the latest version. The admin_changes table records the acting account, event, action and time.

## Read the numbers

- **Overview** combines recent test revenue with current inventory. Occupancy covers active and upcoming published shows and is independent of the revenue period.
- **Occupancy** refreshes every four seconds while visible. Search by event, venue or show number. Compare a hold, purchase and scan in a second tab. Sold includes active confirmed seats, including legacy bookings. Held excludes expired claims. Available is capacity minus sold and held. Checked in counts unique admissions. The system has no exit tracking.
- **Revenue** covers the last 7, 14 or 30 calendar days including today in India. Filter by event, city and test payment source. Captured uses the discounted order amount once, even for group bookings. Net subtracts refunds on the date they were processed. Net can be negative. Refunds due counts pending or failed refunds on payments captured in the period. Legacy bookings without checkout records have no payment value.
- **Export CSV** downloads the filtered report by date, event, city and source. Amounts are in rupees. It contains no attendee emails, payment IDs or QR codes.

## API and verification

All routes under `/api/admin` require a signed-in session and the `X-Admin-Key` header. Writes also require the session CSRF token. The dashboard uses a read-only repeatable-read transaction. Show creation locks the venue and creates its inventory in one transaction. Hold creation takes a shared event lock to coordinate with archiving.

| Method | Path under /api/admin | Purpose |
| --- | --- | --- |
| GET | /overview | Current programme, occupancy and up to 30 days of transaction totals |
| POST | /events | Create a draft |
| PUT | /events/{slug}?revision=N | Update details |
| PUT | /events/{slug}/visibility?revision=N&live=true | Publish, or archive with live=false |
| POST | /events/{slug}/shows?revision=N | Schedule and allocate inventory |
| DELETE | /events/{slug}/shows/{id}?revision=N | Remove an unused show |

The PostgreSQL tests cover authorization, stale edits, venue collisions, hidden drafts, paid and held inventory, expiry, refunds and repeat scans. The browser test checks the publishing lifecycle, mobile reporting, CSV download, automatic hold updates and locking.

This portfolio setup uses a shared admin key and an authenticated account. Before public use, provision individual admin roles with MFA, key rotation and rate limits. Add pagination and incremental updates for a larger catalogue. All financial data in this demo is simulated or from Razorpay test mode.

# SeatRush booking engine

## Try it with two viewers

Open Beyond Orbit in Pune, choose the same time in a normal and a private browser window, then click the same available seat in each. Sign in with a demo account in one window and press **Hold for 5 minutes**. The second window should remove the selection and mark the seat held. Release the hold to make it available again. Confirming creates a persistent demo booking. No money changes hands.

The demo models eight rows of ten seats. Standard costs the advertised price, Comfort adds ₹50 and Premium adds ₹100. Each general admission place consumes one inventory unit. The workshop has 24 places and the other general admission events have 120. These are fictional layouts.

## Consistency rules

- A selection is local until the API grants the hold. Request one to six seats or general admission places. Each account may have one live hold per show.
- PostgreSQL serializes mutations by account, then locks requested inventory rows in ascending unit order. Independent groups can proceed concurrently. General admission uses SKIP LOCKED to allocate free places. Contention can return a retryable 409.
- The database has a unique partial index on active claims for each show and unit. The server snapshots inventory prices in integer paise. If any insert fails, the entire transaction rolls back.
- An unconfirmed hold expires at the earlier of five minutes or show start. Reads treat expired claims as available immediately. The next holder retires the expired claim under the same inventory lock. The original reservation and its items remain in the database for history.
- Confirmation rechecks ownership, active item count, show start and the PostgreSQL clock after locking. Confirmation keeps the seat claim active permanently. Release deactivates all items in the hold. Only the owner can perform either operation.
- Use one requestId UUID for retries of an identical hold. A different payload with the same ID returns 409. Repeating a completed confirmation or release returns the same result. A lost browser response can be reconciled by reloading the show inventory while signed in.

## API

| Method | Path | Behavior |
| --- | --- | --- |
| GET | /api/shows/{show}/inventory | Public units, server time and expiration times. Only the owner sees their own reservation IDs in mine. |
| GET | /api/shows/{show}/stream | Server-sent refresh events and heartbeats. No private booking data. |
| POST | /api/shows/{show}/holds | Acquire a group atomically |
| DELETE | /api/holds/{id} | Release a live hold |
| POST | /api/holds/{id}/confirm-demo | Confirm a live hold in the demo profile only |

All writes require a session and the X-CSRF-TOKEN header. A numbered seat request uses the numeric unit IDs from the inventory response.

```json
{"requestId":"2016bcd3-5a3a-4a20-8fac-e702c5a15f5d","units":[34,35],"quantity":0}
```

For general admission send an empty units array and a positive quantity. The API rejects invalid selections with 400, unavailable or expired claims with 409 and unknown or unowned reservations with 404.

## Live updates

An after-commit listener coalesces updates per show every 250 ms. Browsers fetch an authoritative snapshot when notified, when focused, on expiration and periodically for recovery. A stale client can never override the database decision. The feed is local to one Spring Boot instance. Multiple replicas would need shared event delivery for immediate updates and shared sessions for authentication. Configure proxies to stream event responses without buffering.

## Verification and limits

Maven verify uses a dedicated PostgreSQL test schema. Tests synchronize 24 independent buyers on one seat, replay 12 simultaneous confirmations, race eight identical creation requests, check partial rollback, ownership, expiration and general admission capacity. One test shortens its own test hold to one second after checking the five-minute duration. Browser tests use two independent sessions and check visible changes before the fallback refresh interval.

The development database persists confirmed sample bookings, including bookings made in browser tests. No real payments, refunds or admission credentials are issued. Public deployment still needs rate limits, monitoring, load testing, and an authenticated payment confirmation flow. The concurrency tests check correctness and do not establish a traffic capacity.

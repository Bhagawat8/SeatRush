# SeatRush architecture

React → same-origin Spring Boot service → PostgreSQL

The [Docker release](operations.md) serves the compiled frontend directly from Spring Boot. During development Vite proxies /api to Spring Boot.

The application contains account, catalog and booking packages. The [booking engine](booking.md) uses PostgreSQL transactions to arbitrate conflicting seat requests and server-sent events to notify connected viewers. The [checkout service](payments.md) verifies Razorpay test payments, confirms bookings and recovers interrupted refunds. The server owns identity and access. [Ticket issuance and scanning](tickets.md) use the same database as checkout. A background worker delivers queued confirmation mail separately.

## Data model

- An event describes a production. A show pairs an event with a venue, time, admission type and starting price. Each auditorium should have its own venue record in this version.
- Shows store timestamps with time zones and prices in integer paise. The interface displays India time and rupees.
- A user can save an event once across all shows. Only that user's authenticated session can access their saved list.
- Flyway owns schema changes. Append new versioned migrations to db/migration. The demo and showcase profiles insert fictional shows and preserves show times after the first hold. Keep it isolated from any real inventory.

## Discovery and selection

The catalog requests a city at a time. Search and filters run on individual showtimes before grouping by event. This ensures the advertised price and theatre match the chosen language, date, format and time. Each event detail page requests only its own city and slug. The page can expand the filtered schedule to show every upcoming screening.

The /events/{slug} route accepts city and an optional show ID. Selecting a different date or venue clears the current time. A copied link omits search and account state. A show outside the current result set triggers an unavailable message. A calendar reminder uses UTC timestamps converted from the selected show and the event duration.

The dev server handles client routes. A production static host will need a fallback to index.html for /admin, /gate, /bookings and /events/*, keeping /api/* routed to Spring Boot.

## Recommendations and assistant

[Ask SeatRush](guide.md) combines local semantic search with a read-only snapshot of catalogue, availability and account interests. A suggested ticket group must pass the same server-side hold checks as a manual selection.

## API contract

| Method | Path | Result |
| --- | --- | --- |
| GET | /api/cities | Cities with upcoming shows in the next 30 days |
| GET | /api/shows | Upcoming shows in the next 30 days ordered by time and ID. Optional city and slug parameters narrow the schedule |
| POST | /api/guide | Guest or personalized search and ticket suggestions. Requires CSRF |
| GET | /api/session | Current email, saved slugs and masked CSRF token |
| POST | /api/accounts | Register with JSON email and password. Returns 201 or 409 for duplicate email |
| POST | /api/login | Form encoded email and password. Returns 204 or 401 |
| POST | /api/logout | End the session |
| PUT or DELETE | /api/saved/{slug} | Save or remove a favorite |
| GET | /actuator/health | Application and database health |

Send X-CSRF-TOKEN on browser writes, including login. Only the signed payment webhook is exempt. Refresh the session after login and logout. Passwords are hashed with Spring Security PBKDF2. A restart clears in-memory sessions. Cookies are HttpOnly and SameSite=Lax, with Secure enabled by default outside the local demo.

## Administration

The [admin dashboard](admin.md) combines inventory, admissions and payments in one consistent database snapshot. Event edits, schedule changes and audit records commit together. Only published events appear in discovery, gate schedules and the public inventory API. The booking service rechecks publication when creating holds.

## Before public traffic

Require HTTPS at the public edge. Before handling real customers, separate migration and runtime database identities, add email verification, recovery, off-host alerts and tested backups. The [operations guide](operations.md) covers the current single-instance controls. Add pagination and server-side search before increasing the catalog size. The demo has test payments and fictional inventory.

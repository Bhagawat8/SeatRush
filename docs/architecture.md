# Phase 1 design

React → same-origin /api proxy → Spring Boot → PostgreSQL

One application contains separate account and catalog packages. Keeping one database makes it possible to enforce transactional seat holds in a future booking package. The web app only displays API data. The server owns identity and access.

## Data model

- An event describes a production. A show pairs an event with a venue, time, admission type and starting price. Each auditorium should have its own venue record in this version.
- Shows store timestamps with time zones and prices in integer paise. The interface displays India time and rupees.
- A user can save an event once across all shows. Only that user's authenticated session can access their saved list.
- Flyway owns schema changes. Append new versioned migrations to db/migration. The demo profile inserts fictional shows and rolls dates forward on startup. Keep it isolated from any real inventory.

## API contract

| Method | Path | Result |
| --- | --- | --- |
| GET | /api/shows | Next 100 shows by start time |
| GET | /api/session | Current email, saved slugs and masked CSRF token |
| POST | /api/accounts | Register with JSON email and password. Returns 201 or 409 for duplicate email |
| POST | /api/login | Form encoded email and password. Returns 204 or 401 |
| POST | /api/logout | End the session |
| PUT or DELETE | /api/saved/{slug} | Save or remove a favorite |
| GET | /actuator/health | Application and database health |

Send X-CSRF-TOKEN on all writes, including login. Refresh the session after login and logout. Passwords are hashed with Spring Security PBKDF2. A restart clears in-memory sessions. Cookies are HttpOnly and SameSite=Lax, with Secure enabled by default outside the local demo.

## Before public traffic

Use HTTPS and one origin for the frontend and API. Use separate migration and runtime database accounts, managed secrets, abuse controls on sign-up and login, email verification, recovery, monitoring and backups. Add pagination and server-side search before increasing the catalog size. The demo has no payment processing or real ticket inventory.

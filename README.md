# SeatRush

**Full-stack live event ticketing platform built with Java 21, Spring Boot 4.2, React 19, TypeScript, PostgreSQL 17, and on-device semantic AI.**

Discover movies, concerts, sports, theatre, comedy, and workshops across Pune, Mumbai, Bengaluru, and Delhi. Pick exact adjacent seats on a live interactive seat map, hold them atomically without double-booking, complete checkout with server-side pricing and refund recovery, issue single-use QR tickets, verify entry via a browser camera scanner, and monitor revenue, occupancy, and service health from an RBAC-protected admin console.

**[Live Demo on Render](https://seatrush-69qi.onrender.com/)** · [Try Demo Walkthrough](#quick-walkthrough) · [Architecture](#architecture) · [Engineering Highlights](#what-makes-seatrush-stand-out) · [File Structure](#project-structure) · [Run Locally](#run-locally)

> **Live demo note:** Hosted on Render Free + Neon PostgreSQL Free (Singapore region). If the service has been idle for 15+ minutes, the first request takes **~50–60 seconds** to wake up. Click **Sign in → Try demo account** to explore bookings, coupons, QR tickets, and refunds immediately—no signup or real card required. All events, occupancy, and payments are fictional/simulated for portfolio demonstration.

![Java 21](https://img.shields.io/badge/Java-21-007396?logo=openjdk&logoColor=white)
![Spring Boot 4.2](https://img.shields.io/badge/Spring_Boot-4.2.1-6DB33F?logo=springboot&logoColor=white)
![React 19](https://img.shields.io/badge/React-19.3-61DAFB?logo=react&logoColor=171623)
![TypeScript](https://img.shields.io/badge/TypeScript-7.1-3178C6?logo=typescript&logoColor=white)
![PostgreSQL 17](https://img.shields.io/badge/PostgreSQL-17-4169E1?logo=postgresql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker-Non--Root_512MiB-2496ED?logo=docker&logoColor=white)
![Playwright](https://img.shields.io/badge/Playwright-14_E2E_Tests-2EAD33?logo=playwright&logoColor=white)

![SeatRush natural-language search and ticket suggestions](docs/assistant.jpg)

---

## Live Preview

| Discovery & Filters | Interactive Seat Map | Test Checkout & Coupons | Admin Operations |
| :---: | :---: | :---: | :---: |
| ![Desktop discovery](docs/discovery.jpg) | ![Interactive seat map](docs/booking.jpg) | ![Checkout preview](docs/checkout.jpg) | ![Admin dashboard](docs/admin.jpg) |

| Mobile Showtimes | QR Ticket Wallet | Gate Scanner | Mobile AI Assistant |
| :---: | :---: | :---: | :---: |
| ![Mobile showtimes](docs/mobile-showtimes.jpg) | ![QR ticket mobile](docs/ticket-mobile.jpg) | ![Gate scanner mobile](docs/gate-mobile.jpg) | ![Assistant mobile](docs/assistant-mobile.jpg) |

---

## What Makes SeatRush Stand Out

Most portfolio ticketing apps stop at CRUD forms and optimistic frontend state. SeatRush is engineered around **the hard systems problems real ticketing platforms solve**:

| Capability | How SeatRush Solves It |
| --- | --- |
| **Zero Double-Booking** | Transactional PostgreSQL row locking (`FOR UPDATE` in sorted seat order), `SKIP LOCKED` for general admission allocation, a partial unique index (`single_active_claim`), atomic `clock_timestamp()` predicates, and idempotent `request_id` replay protection. |
| **Zero-Cron Hold Expiry** | 5-minute seat holds expire dynamically in SQL (`expires_at > clock_timestamp()`). Unpaid seats instantly become available to the next buyer without waiting for a cleanup job—and expired claims are retired safely under the inventory lock on reuse. |
| **Live Availability (SSE)** | `@TransactionalEventListener` emits show dirtiness *only after commit*. Updates are coalesced every 250 ms and broadcast over an indexed `ConcurrentHashMap<Long, Set<SseEmitter>>` on a bounded background executor (network I/O never holds DB locks or synchronized monitors). |
| **Resilient Payment & Refund State Machine** | All prices and coupons (`RUSH10`, `STAGE15`) are computed server-side in integer paise. Includes Razorpay HMAC-SHA256 verification (constant-time `MessageDigest.isEqual`), `LATE_CAPTURE` auto-refund if payment arrives after hold expiry, idempotent refund keys (`X-Refund-Idempotency`), webhook wake-ups, and a `SKIP LOCKED` reconciliation worker. |
| **Race-Proof QR Gate Scanning** | Each ticket carries an unguessable `SR1:` + 64-hex token. Gate scans and customer cancellations take the **same `FOR UPDATE OF c` checkout lock**, making "admit and refund the same ticket simultaneously" mathematically impossible. |
| **On-Device Semantic AI (₹0 LLM Cost)** | Embeds a quantized **MiniLM-L6-v2** ONNX model directly inside the Spring Boot JVM via LangChain4j. Zero external LLM API keys, zero user prompts leaving the server, hybrid hard-constraint parsing + cosine similarity + personalization from saved/booked events + aisle-aware contiguous seat selection. |
| **Consistent Admin Analytics** | Runs under `Isolation.REPEATABLE_READ` so revenue, refunds, live holds, and gate check-ins reflect the exact same snapshot. Includes optimistic locking (`revision`) on event edits, `duration + 20m` venue overlap locking, CSV formula-injection neutralization, and Micrometer service health metrics. |
| **Hardened, Tiny Container** | Single-origin multi-stage Docker build (React compiled directly into Spring Boot static assets), running as non-root UID `10001` with a read-only root filesystem, `cap_drop: [ALL]`, `no-new-privileges`, `512 MiB` RAM cap, and `-Xmx192m` `UseSerialGC`. |

---

## Architecture

SeatRush deploys as a **single-origin Java container backed by PostgreSQL** (with Vite proxying `/api`, `/images/cover-*`, and OAuth2 routes during local development). Serving the SPA and API from one origin eliminates CORS complexity and keeps `HttpOnly` + `SameSite=Lax` + CSRF cookie protection airtight.

```mermaid
flowchart LR
    U["Browser / Mobile PWA<br/>React 19 + TypeScript"] -->|HTTPS · Same-Origin| E["Spring Security Edge<br/>CSP · CSRF · RequestLimits · ClientAddress"]
    E -->|Static Assets + SPA Routes| S["Compiled Vite Bundle<br/>Lazy Chunks + SW Offline View"]
    E -->|REST + SSE| A["Spring Boot 4.2 API<br/>Java 21 · Tomcat"]

    subgraph Core["Application Modules"]
        ACC["account<br/>RBAC · JDBC Sessions · OAuth2"]
        CAT["catalog<br/>Cities · Shows · Cache-Control"]
        BK["booking<br/>Holds · SSE Feed · Checkout · QR Tickets"]
        ADM["admin<br/>CRUD · Covers · Dashboard · Metrics"]
        AI["guide<br/>Hybrid Parser · Local MiniLM ONNX"]
    end

    A --> Core
    Core -->|JdbcClient + Flyway V1–V8| DB[("PostgreSQL 17<br/>(Neon in Cloud)")]
    BK -->|HMAC Verify / Reconcile| RZP["Razorpay Test API<br/>or Local Simulator"]
    BK -->|Async Outbox Worker| SMTP["SMTP Mail<br/>(Optional / Preview)"]
```

### Atomic Booking, Payment & Gate-Entry Lifecycle

```mermaid
sequenceDiagram
    actor User
    participant UI as React SeatMap / Checkout
    participant API as Spring Boot API
    participant DB as PostgreSQL 17
    participant SSE as BookingFeed (SSE)
    actor Staff as Gate Scanner

    User->>UI: Pick adjacent seats (max 6)
    UI->>API: POST /api/shows/{id}/holds (requestId, units)
    API->>DB: Lock account -> FOR SHARE show -> FOR UPDATE sorted inventory
    DB-->>API: Insert 5-min reservation (partial unique index guards seat)
    API-->>SSE: Publish Changed(showId) after commit
    SSE-->>UI: Coalesced 250ms "refresh" to all viewers
    API-->>UI: 200 Receipt (server totalPaise, expiresAt)

    User->>UI: Apply RUSH10 & pay
    UI->>API: POST /api/checkout/{id} (coupon)
    API->>DB: Lock reservation & coupon, store server-priced amount
    UI->>API: POST /api/checkout/{id}/simulate or /verify (HMAC-SHA256)
    API->>DB: Confirm hold atomically, issue unique SR1 QR tokens, queue mail
    Note over API,DB: If payment arrives after expiry -> mark LATE_CAPTURE & queue refund

    Staff->>API: POST /api/gate/scan (showId, SR1 token)
    API->>DB: Lock checkouts FOR UPDATE OF c (shared with cancel)
    DB-->>API: ADMITTED once / DUPLICATE / CANCELLED / WRONG_SHOW / ENDED
```

---

## Engineering Deep-Dive & Efficiency

### 1. Concurrency & Data Integrity
- **Deadlock-free seat locking:** `BookingService.hold()` locks the buyer account (`FOR UPDATE`), checks publication (`FOR SHARE`), then locks requested seats in **ascending `unit` order** (`ORDER BY unit FOR UPDATE`) so competing group requests never deadlock.
- **General admission throughput:** `allocateGeneral()` uses `ORDER BY i.unit LIMIT :count FOR UPDATE OF i SKIP LOCKED` so concurrent buyers grab non-overlapping places instead of piling up on the same rows.
- **Idempotency everywhere:** Seat holds require a client-generated `requestId` UUID (`UNIQUE (account_id, request_id)`), repeated confirmations/releases return the original state safely, and refunds send an `X-Refund-Idempotency` header.
- **Aisle-accurate layouts:** Forward migration `V8__fix_cinema_aisles.sql` backfills `aisle_before` on legacy 10-seat cinema layouts, matching `build_inventory()` for 10-seat (`5 | 5` / `3 | 7`), 12-seat (`6 | 6`), and 18-seat (`9 | 9`) auditoriums. Both the UI and AI guide honor `aisle_before` so seats are never suggested across an aisle gap.

### 2. Performance & Runtime Efficiency
All figures below are **measured directly from this repository's build and local test runs**:

| Metric | Measured Value | How It Is Achieved |
| --- | --- | --- |
| **Main JS bundle** | `314.94 kB` (`100.83 kB` gzip) | Vite code-splitting with no heavy UI framework bloat |
| **Lazy-loaded chunks** | `Admin` `29.74 kB` · `Scanner` `136.12 kB` · `receipt` `419.56 kB` (`pdf-lib`) | Loaded only when visiting `/admin`, `/gate`, or exporting PDFs |
| **Container memory budget** | `512 MiB` limit · `-Xmx192m` heap (`UseSerialGC`) | Fits both Spring Boot and quantized ONNX MiniLM inside free-tier hosting |
| **Startup time (local JAR)** | `~12.4 s` incl. Flyway validation & migration | `spring.main.banner-mode=off`, minimal auto-config, Hikari `minimum-idle=0` |
| **Public catalog caching** | `Cache-Control: public, max-age=30, stale-while-revalidate=60` | Overrides Spring Security's default `no-store` on `/api/cities` and `/api/shows`; covers use `max-age=86400, immutable` |
| **Inventory network hygiene** | Zero polling while SSE is open | `useInventory` falls back to 12 s polling *only* if `EventSource` disconnects; monotonic version counter discards stale responses |
| **Client-side media offloading** | QR PNGs & PDF receipts rendered in browser | Zero server CPU/RAM spent generating PDFs or QR bitmaps (`qrcode.react` + `pdf-lib`) |
| **HTTP compression** | Enabled for HTML/CSS/JS/JSON/SVG | Configured natively in `application.properties` |

### 3. Hybrid Local AI ("Ask SeatRush")
- **Multi-turn state tracking (`GuideQuery`):** Understands Indian currencies (`₹600`, `Rs 1,000`, `1k`), strict vs inclusive limits (`under` vs `up to`), `total` vs `per ticket`, group sizes (`for two`, `couple`, `3 friends`), relative Indian dates (`tonight`, `this weekend`, `next Friday`, ISO dates), IST time windows (`morning`, `evening`, `after 6 pm`), cities (`Pune`, `Mumbai`, `Bengaluru`, `Delhi`), languages, formats (`IMAX`, `3D`, `2D`), and title similarity (`more like Beyond Orbit`).
- **Semantic ranking (`LocalEncoder`):** Lazily loads `AllMiniLmL6V2QuantizedEmbeddingModel`, caches public catalog document vectors in memory, scores cosine similarity + lexical boost + user interest affinity (from saved events and paid bookings), and diversifies cold-start picks across categories.
- **Exact seat pairing (`GuideService`):** Scans available inventory under the extracted hard constraints to propose the cheapest centered contiguous block in a single row—without crossing aisles or exceeding budget—and hands off cleanly to `?booking=1&suggest=...` for user review before holding.
- **Graceful fallback:** If ONNX fails to initialize, semantic scoring degrades cleanly to structured catalogue filters rather than taking down discovery.

### 4. Security & Reliability Controls
- **Authentication & RBAC:** PBKDF2 password hashing (`Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()`), JDBC-backed sessions (`spring_session` table, 30-min timeout), optional Google OAuth2 (`verified` email enforced), email verification/reset tokens stored strictly as SHA-256 digests with 20-minute expiry, and role checks (`USER`, `STAFF`, `ORGANIZER`, `ADMIN`).
- **Request & Header Hardening:** Strict CSP (`default-src 'self'`, `frame-ancestors 'none'`, Razorpay allow-listed only), `Referrer-Policy: no-referrer`, `Permissions-Policy: camera=(self), microphone=(), geolocation=()`, `X-Content-Type-Options: nosniff`, `HttpOnly` + `SameSite=Lax` + `Secure` cookies (outside local HTTP demo), and CSRF tokens required on all browser writes including login and `/api/guide`.
- **Anti-spoofing Rate Limiting:** `RequestLimits` runs *before* authentication (login/signup: `15/min`, demo/complete: `10/min`, recover/verify: `5/min`, AI guide: `60/min`, holds: `30/min`, staff: `90/min`) with `Retry-After` headers and a bounded 8,192-entry map + overflow pool. `ClientAddress` ignores `CF-Connecting-IP` by default so attackers cannot spoof headers; it activates only when explicitly opted in (`SEATRUSH_TRUST_CLOUDFLARE=true`) behind a verified Cloudflare origin.
- **Safe Uploads & Exports:** Cover uploads reject anything other than JPEG/PNG, enforce `64×64` to `4 MP` and `2 MB` caps, re-encode onto a white-backed RGB JPEG (preventing transparent PNG blackouts and stripping metadata), and cap width at `1000 px`. Revenue CSV exports neutralize spreadsheet formulas (`=`, `+`, `@`, `-`).
- **Minimal Exposure & Graceful Shutdown:** Only `/actuator/health`, `/actuator/health/liveness`, and `/actuator/health/readiness` are public (status only, no details/components); all other `/actuator/**` endpoints are denied. Unknown `/api/*`, `/assets/*`, and `/images/*` paths return real `404` responses rather than `index.html`. Graceful shutdown waits up to 15 s for in-flight requests.

---

## Database Schema & Flyway Migrations

Flyway owns schema evolution under `backend/src/main/resources/db/migration/` (`clean-disabled=true`). Never edit an applied migration—only append new versioned files.

| Migration | Purpose |
| --- | --- |
| `V1__accounts_and_catalog.sql` | `accounts`, `events`, `venues`, `shows`, `saved_events` with time/event indexes |
| `V2__event_details.sql` | Event genre, duration, audience, highlights; venue area; show language & format |
| `V3__booking_inventory.sql` | Immutable `inventory` units, `reservations`, `reservation_items`, `single_active_claim` partial unique index |
| `V4__checkout.sql` | `checkouts` payment/refund state machine, idempotent `receipt` & `refund_key`, `checkout_recovery` index |
| `V5__tickets.sql` | Unique `SR1:` gate `tickets`, `confirmation_mail` async outbox table |
| `V6__administration.sql` | Event `visibility` (`DRAFT`/`LIVE`/`ARCHIVED`), optimistic `revision`, `admin_changes` audit log, reporting indexes |
| `V7__accounts_and_layouts.sql` | `spring_session` JDBC tables, RBAC roles, `account_links` token digests, `covers` table, venue aisle geometry, `build_inventory()` SQL function, `coupons` (`RUSH10`, `STAGE15`) |
| `V8__fix_cinema_aisles.sql` | Forward backfill aligning legacy 10-seat reserved cinema aisles (`aisle_after = 5`, `aisle_before` on seat 6) |

In `demo` and `showcase` profiles, repeatable scripts under `db/demo/` seed 4 Indian cities (`Pune`, `Mumbai`, `Bengaluru`, `Delhi`), 16+ fictional events across 6 categories, and a daily `CalendarJob` (00:05 IST) calling `fill_calendar()` to keep upcoming showtimes populated without touching booked shows.

---

## API Reference

All browser write requests require `X-CSRF-TOKEN` (retrieved from `GET /api/session`). Only `POST /api/payments/webhook` is CSRF-exempt, authenticated via `X-Razorpay-Signature` HMAC-SHA256.

### Discovery & AI Guide (Public)
| Method | Endpoint | Description |
| --- | --- | --- |
| `GET` | `/api/cities` | Distinct cities with live shows in the next 30 days (`Cache-Control: public, max-age=30, stale-while-revalidate=60`) |
| `GET` | `/api/shows?city=&slug=` | Upcoming live showtimes in the next 30 days, sorted by time and ID |
| `POST` | `/api/guide` | Hybrid semantic + structured event search and contiguous seat suggestions (personalized when signed in) |
| `GET` | `/api/support` | Configured support contact email |
| `GET` | `/images/cover-{id}.jpg` | Uploaded event cover JPEG (`Cache-Control: public, max-age=86400, immutable`) |

### Accounts & Identity
| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/session` | Public | Returns session profile, role, saved slugs, feature flags (`google`, `mail`), and CSRF token |
| `POST` | `/api/accounts` | Public | Register account (`email`, 12–128 char `password`); returns `201` or `409` |
| `POST` | `/api/login` | Public | Form-encoded login (`email`, `password`); returns `204` or `401` |
| `POST` | `/api/logout` | Auth | Invalidates JDBC session; returns `204` |
| `POST` | `/api/accounts/demo` | Public (`demo`/`showcase`) | Creates an isolated temporary customer session |
| `PUT` | `/api/accounts/profile` | Auth | Update display name and phone (non-demo accounts) |
| `DELETE` | `/api/accounts/profile` | Auth (`USER`) | Anonymizes/disables account when no active holds, upcoming tickets, or pending refunds exist |
| `POST` | `/api/accounts/recover` | Public | Queues password reset link (20-min expiry, SHA-256 token digest) |
| `POST` | `/api/accounts/verify` | Auth | Queues email verification link |
| `POST` | `/api/accounts/complete` | Public | Redeems `verify` or `reset` token (`token`, `purpose`, `password`) and revokes old sessions |
| `PUT` / `DELETE` | `/api/saved/{slug}` | Auth | Save or remove favorite event (idempotent) |

### Inventory, Holds, Checkout & Tickets
| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/shows/{show}/inventory` | Public | Live seat states (`AVAILABLE`, `HELD`, `BOOKED`), `mine` UUID for current user, `serverTime` |
| `GET` | `/api/shows/{show}/stream` | Public | Server-Sent Events stream (`refresh`, `heartbeat`), capped at 6/IP and 128/JVM |
| `POST` | `/api/shows/{show}/holds` | Auth | Atomic 5-min hold (`requestId`, `units` or `quantity`, max 6) |
| `DELETE` | `/api/holds/{id}` | Auth (owner) | Releases an active unpaid hold |
| `GET` | `/api/checkout/config` | Auth | Payment mode (`LOCAL` or `RAZORPAY_TEST`) and public key ID |
| `GET` | `/api/checkout` | Auth | User's booking, payment, and refund history |
| `POST` | `/api/checkout/{id}/quote` | Auth (owner) | Server-calculated coupon quote (`RUSH10`, `STAGE15`) |
| `POST` | `/api/checkout/{id}` | Auth (owner) | Starts/resumes checkout order with locked server-side pricing |
| `POST` | `/api/checkout/{id}/simulate` | Auth (owner, `LOCAL`) | Simulates payment success or failure |
| `POST` | `/api/checkout/{id}/verify` | Auth (owner, `RAZORPAY_TEST`) | Verifies Razorpay HMAC signature and fetches authoritative payment state |
| `POST` | `/api/checkout/{id}/sync` | Auth (owner) | Reconciles pending payment or refund status with gateway |
| `POST` | `/api/checkout/{id}/cancel` | Auth (owner) | Cancels unused booking ≥2 hours before showtime and triggers full refund |
| `POST` | `/api/checkout/{id}/retry-refund` | Auth (owner) | Rotates `refund_key` and retries a `REFUND_FAILED` order |
| `POST` | `/api/payments/webhook` | HMAC Header | Signed Razorpay webhook that wakes reconciliation worker (`204`) |
| `GET` | `/api/checkout/{id}/tickets` | Auth (owner) | Returns per-guest `SR1:` QR codes (omitted after admission/end) + confirmation email preview |

### Gate Operations, Admin & Health
| Method | Endpoint | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/gate/shows` | `STAFF` / `ADMIN` | Live/upcoming shows with admitted vs total counts |
| `POST` | `/api/gate/scan` | `STAFF` / `ADMIN` | Atomic single-use entry check (`ADMITTED`, `DUPLICATE`, `INVALID`, `WRONG_SHOW`, `CANCELLED`, `ENDED`, `TOO_EARLY`) |
| `GET` | `/api/admin/overview` | `ADMIN` / `ORGANIZER` | `REPEATABLE READ` snapshot: events, venues, occupancy, 30-day cashflow, `ServiceMetrics` |
| `POST` | `/api/admin/venues` | `ADMIN` / `ORGANIZER` | Adds venue/auditorium with row width & aisle config |
| `POST` | `/api/admin/covers` | `ADMIN` / `ORGANIZER` | Validates, resizes, and stores cover JPEG |
| `POST` / `PUT` | `/api/admin/events` / `/{slug}` | `ADMIN` / `ORGANIZER` | Creates draft or updates event with optimistic `revision` check |
| `PUT` | `/api/admin/events/{slug}/visibility` | `ADMIN` / `ORGANIZER` | Publishes (`LIVE`) or archives (`ARCHIVED`) safely |
| `POST` / `DELETE` | `/api/admin/events/{slug}/shows[/{id}]` | `ADMIN` / `ORGANIZER` | Schedules single/14-day series with 20-min overlap guard, or removes unbooked future show |
| `POST` | `/api/admin/roles` | `ADMIN` | Promotes/updates verified user role and revokes target sessions |
| `GET` | `/actuator/health/{liveness,readiness}` | Public | Minimal `{ "status": "UP" }` probes; all other actuator routes denied |

---

## Tech Stack

| Layer | Technologies |
| --- | --- |
| **Backend** | Java 21, Spring Boot 4.2.1 (Web MVC, Security, JDBC, Session JDBC, OAuth2 Client, Validation, Mail, Actuator), Flyway, PostgreSQL 17, LangChain4j `all-minilm-l6-v2-q` (`1.25.0-beta35`) |
| **Frontend** | React 19.3.1, TypeScript ~7.1.2, Vite 8.4.5, `oxlint`, `lucide-react`, `qrcode.react`, `jsqr`, `pdf-lib`, `@fontsource-variable/manrope`, `@fontsource-variable/space-grotesk` |
| **Testing & QA** | JUnit 5, Spring Boot Test / MockMvc, Playwright 1.66.1 (Chromium desktop + mobile + synthetic camera), k6 Docker load testing, Node release smoke script |
| **DevOps & Cloud** | Multi-stage Docker (non-root Alpine/Jammy JRE), Docker Compose, GitHub Actions CI (`verify.yml`), Render Blueprint (`render.yaml`), Neon PostgreSQL |

---

## Project Structure

```text
SeatRush/
├── .github/workflows/
│   └── verify.yml                     # CI: disposable Postgres -> Maven verify -> Docker build/smoke -> lint, audit & 14 Playwright E2E tests
├── Dockerfile                         # 3-stage build: Node 24 web -> Temurin JDK 21 compile -> non-root JRE 21 release (-Xmx192m)
├── compose.yaml                       # Local full release stack (app + Postgres 17) with read-only rootfs & 512 MiB cap
├── render.yaml                        # Render Free Blueprint (Singapore, readiness check, deploy-after-CI)
├── backend/
│   ├── pom.xml                        # Spring Boot 4.2.1, JDBC, Security, Flyway, LangChain4j MiniLM, Mail, Actuator
│   └── src/
│       ├── main/java/app/seatrush/
│       │   ├── SeatRushApplication.java
│       │   ├── WebRoutes.java         # Explicit SPA route forwarding + strict 404 handler for missing API/assets
│       │   ├── account/
│       │   │   ├── AccountController.java   # /api/session, signup, saved events
│       │   │   ├── ClientAddress.java       # Safe client IP resolution (CF-Connecting-IP opt-in only)
│       │   │   ├── IdentityService.java     # Demo guest, Google OAuth2, test staff seeding, email links, session revocation
│       │   │   ├── ProfileController.java   # Profile update, password recovery, account deletion, admin role grants
│       │   │   ├── RequestLimits.java       # Pre-auth per-route/IP rate limiter with bounded overflow pool
│       │   │   └── SecurityConfig.java      # CSP/HSTS-ready headers, CSRF, RBAC matchers, PBKDF2, OAuth2
│       │   ├── admin/
│       │   │   ├── AdminController.java     # Admin REST endpoints & 409 conflict mapping
│       │   │   ├── CoverController.java     # Validated JPEG/PNG cover uploads + immutable cached serving
│       │   │   ├── Dashboard.java           # REPEATABLE READ revenue, occupancy & pending refund snapshot
│       │   │   ├── EventManager.java        # Draft/publish/archive, optimistic revision locking, venue overlap guard
│       │   │   └── ServiceMetrics.java      # Aggregated Micrometer /api/ latency, errors, rate limits & heap usage
│       │   ├── booking/
│       │   │   ├── BookingController.java   # Inventory snapshot, SSE stream, hold & release endpoints
│       │   │   ├── BookingFeed.java         # Post-commit coalesced SSE broadcaster indexed by showId
│       │   │   ├── BookingService.java      # Sorted FOR UPDATE locks, SKIP LOCKED GA, idempotent holds/cancels
│       │   │   ├── CheckoutController.java  # Quotes, start, simulate, verify, sync, cancel, retry-refund, webhook
│       │   │   ├── CheckoutService.java     # Payment/refund state machine + SKIP LOCKED reconciliation job
│       │   │   ├── Razorpay.java            # Razorpay test HTTP client, HMAC-SHA256 verification, idempotent refunds
│       │   │   ├── TicketController.java    # Ticket wallet & gate scan endpoints
│       │   │   ├── TicketDelivery.java      # Per-seat SR1 token issuance + async SMTP outbox worker
│       │   │   └── TicketService.java       # Wallet query, gate show list & race-safe single-entry scanner
│       │   ├── catalog/
│       │   │   ├── CalendarJob.java         # Midnight IST demo calendar replenishment job
│       │   │   └── ShowController.java      # Cacheable /api/cities and /api/shows endpoints
│       │   └── guide/
│       │       ├── GuideCatalogue.java      # Read-only catalog, user interests & open-seat loader
│       │       ├── GuideController.java     # POST /api/guide with request validation
│       │       ├── GuideQuery.java          # Multi-turn natural-language constraint extractor (IST, ₹, party, format)
│       │       ├── GuideService.java        # Hybrid semantic + lexical ranking, diversification & contiguous seat finder
│       │       └── LocalEncoder.java        # Lazy quantized all-minilm-l6-v2-q ONNX encoder & vector cache
│       ├── main/resources/
│       │   ├── application.properties             # Shared datasource, Hikari, mail, graceful shutdown, probes, sessions
│       │   ├── application-demo.properties        # Local dev defaults (127.0.0.1, demo seeds, optional .local overrides)
│       │   ├── application-showcase.properties    # Container/Render tuning (SEATRUSH cookie, Tomcat caps, ECS JSON logs)
│       │   ├── missing.html                       # Styled 404 page
│       │   └── db/
│       │       ├── migration/V1..V8__*.sql        # Immutable Flyway schema evolution
│       │       └── demo/                          # Repeatable sample catalog, rolling calendar & seat generation
│       └── test/java/app/seatrush/                # 43 JUnit tests (concurrency races, checkout, webhooks, SMTP sink, AI, RBAC, limits)
├── frontend/
│   ├── index.html                                 # Metadata & Open Graph tags (pointing to live Render URL)
│   ├── playwright.config.ts                       # Local Chrome / CI Chromium E2E configuration
│   ├── vite.config.ts                             # Dev/preview proxy to 127.0.0.1:8080
│   ├── public/
│   │   ├── favicon.svg
│   │   ├── images/                                # 9 local poster/cover JPEGs
│   │   ├── offline.html & offline.js              # Offline ticket fallback viewer
│   │   └── sw.js                                  # Service Worker caching /bookings offline shell
│   ├── src/
│   │   ├── main.tsx, App.tsx, App.css, index.css  # App shell, cached cities, Spotlight, routing, design tokens
│   │   ├── Account.tsx, Dialog.tsx, Info.tsx      # Auth modal (login/signup/demo/reset/delete), native <dialog>, info pages
│   │   ├── Details.tsx/css, Events.tsx, Filters.tsx, Discovery.css
│   │   ├── api.ts, catalog.ts, navigation.ts      # Typed fetch helpers, IST formatting, price/money helpers, URL routing
│   │   ├── booking/                               # Booking, SeatMap (Best Available + aisles), useInventory (SSE), Checkout, MyBookings, payments, receipt (PDF)
│   │   ├── guide/                                 # Assistant modal & Recommendations rail
│   │   ├── tickets/                               # Wallet (QR PNG/PDF/offline) & Scanner (camera jsQR + image upload)
│   │   └── admin/                                 # Admin console, Analytics (charts/CSV), Events editor & cover upload, model
│   └── tests/                                     # 14 Playwright E2E specs (admin, booking, discovery, guide, schedule)
├── scripts/
│   ├── start-docker.ps1       # One-command Windows full Docker release launcher & secret generator
│   ├── start-api.ps1          # Windows embedded Postgres + Maven verify + JAR launcher
│   ├── local-db.ps1           # Embedded PostgreSQL 17 lifecycle helper
│   ├── smoke.mjs              # Read-only release smoke checks (health, headers, cookies, routes, 401/404)
│   ├── load-test.js           # k6 10-VU simultaneous same-seat contention test (SESSION/SEATRUSH compatible)
│   └── run-load-test.ps1      # Docker runner for k6 load test against local Compose stack
└── docs/                      # Deep-dive module guides & desktop/mobile screenshots
```

---

## Verified Quality & Testing

Every change is verified against a **real PostgreSQL 17 database** and **real Chromium browser**—not mocked persistence:

- **Backend (`./mvnw -B verify`):** **43/43 tests passing**
  - `BookingTests`: 24-thread same-seat contention race, idempotent retry, zero-cron expiry, mutual exclusion between cancellation and 24-thread gate scans, GA capacity enforcement.
  - `CheckoutTests`: server-priced coupons, HMAC callback tampering, currency/amount mismatch rejection, `LATE_CAPTURE` auto-refund, refund timeout retry idempotency, webhook wake-up, real local SMTP sink test (`SmtpSink.java`), live-key block.
  - `GuideTests`: real MiniLM paraphrase search, multi-turn constraints, aisle/row non-bridging, cold-start vs personalized recommendations, CSRF & size validation.
  - `AdminTests` & `ServiceMetricsTests`: RBAC/CSRF checks, draft isolation, optimistic conflict rejection, 20-min overlap rejection, independent-date cash/refund accounting, Micrometer aggregation.
  - `ClientAddressTests`, `RequestLimitsTests`, `BookingFeedTests`, `SeatRushApplicationTests`: header-spoofing rejection, overflow-pool rate limits, SSE caps, health probe minimalism.
- **Frontend:** `oxlint` (**0 warnings, 0 errors**), `tsc -b && vite build` passing, `npm audit --omit=dev` (**0 vulnerabilities**).
- **Playwright E2E (`npm test -- --workers=1`):** **14/14 scenarios passing** across desktop and mobile (`320 px`, `360 px`, `375 px`) including dual-browser live seat locking/release/booking/cancellation, synthetic camera QR admission + duplicate rejection, offline `/bookings` fallback, admin event lifecycle + live hold tracking + CSV export, and natural-language AI seat handoff.
- **Live Contention Probe:** 20 simultaneous demo sessions racing for one reserved seat returned **`1 × 200 OK`, `19 × 409 Conflict`, `0` unexpected errors**.
- **CI Pipeline:** [verify.yml](.github/workflows/verify.yml) runs on pushes/PRs to `main`—disposable Postgres → Maven verify → non-root Docker build → `smoke.mjs` → `oxlint` → `npm audit` → all 14 Chromium E2E tests.

---

## Quick Walkthrough

Try these on the **[live Render demo](https://seatrush-69qi.onrender.com/)** (or locally):

1. **Discover & filter:** Pick **Pune**, filter by **Movies → English / IMAX 3D / Evening**, open **Beyond Orbit**, compare theatres, copy a shareable link, or export an `.ics` calendar reminder.
2. **Ask AI:** Click **Ask AI** and type `Hindi movies for two under ₹600 total`, follow up with `After 6 pm`, then click **Review seats** (notice seats are pre-selected on the same side of the aisle—never held until you confirm).
3. **Hold seats live:** Sign in with **Try demo account**, select up to 6 seats (or use **Best available**), click **Hold for 5 minutes**, and open the same show in a private window to watch the seat lock update in real time.
4. **Checkout & recover:** Apply **`RUSH10`**, click **Simulate failure**, leave to **My bookings**, click **Resume checkout** while the timer runs, then click **Simulate success**.
5. **QR tickets & refunds:** Open **Open digital tickets** to download individual PNGs, a bundled PDF, or save offline for the current tab, preview the confirmation email, and cancel any unused booking **≥ 2 hours before showtime** to watch the refund complete and seats reopen.
6. **Staff tools (local demo only):** Sign in at `/admin` (`admin@staff.seatrush.invalid`) or `/gate` (`staff@staff.seatrush.invalid`) with the generated local key files under `.local/` to publish events, view live occupancy/metrics, or scan a downloaded ticket twice.

---

## Run Locally

### Option 1 — Full Release Stack in Docker (Recommended)
Requires Docker Desktop and PowerShell 7 on Windows:

```powershell
.\scripts\start-docker.ps1            # Builds & starts http://127.0.0.1:18080 (+ Postgres on 55433)
.\scripts\start-docker.ps1 -Stop      # Stops stack while keeping volume data
```

Credentials are generated once and stored safely in git-ignored `.local/` (`p8-password`, `p8-admin`, `p8-gate`). On Linux/macOS, create `.env.docker` and use `docker compose --env-file .env.docker -p seatrush8 --profile full up --build --wait` (see [docs/operations.md](docs/operations.md)).

### Option 2 — Windows Development Setup (Embedded PostgreSQL 17)
Requires Node 24, JDK 21, and PowerShell:

```powershell
# First-time setup (skip if .tools and frontend/node_modules already exist)
npm.cmd install --prefix .tools @embedded-postgres/windows-x64@17.12.0-beta.19
npm.cmd ci --prefix frontend

# Terminal 1: start embedded DB (55432), run Maven verify & launch API (8080)
.\scripts\start-api.ps1

# Terminal 2: launch Vite dev server (5173) with proxy to 8080
npm.cmd run dev --prefix frontend
```

Stop Postgres later with `.\scripts\local-db.ps1 -Stop`.

### Option 3 — k6 Concurrency Load Test
Verify 10 virtual users racing for the exact same seat inside Docker:

```powershell
.\scripts\run-load-test.ps1
```

### Release Smoke Check
Validate any local or deployed HTTPS environment (read-only):

```sh
node scripts/smoke.mjs https://seatrush-69qi.onrender.com
```

---

## Key Environment Variables

| Variable | Default / Required | Purpose |
| --- | --- | --- |
| `DB_URL` / `DB_USER` / `DB_PASSWORD` | Required (`DB_PASSWORD`) | PostgreSQL JDBC connection (`sslmode=verify-full` recommended in cloud) |
| `SPRING_PROFILES_ACTIVE` | `showcase` (Docker) | `demo` (local dev) or `showcase` (single-origin release image) |
| `COOKIE_SECURE` | `true` | Keep `true` behind HTTPS; disabled only in local HTTP Compose |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `native` (Render) | Resolves client IP safely behind Render's proxy |
| `SEATRUSH_TRUST_CLOUDFLARE` | `false` | Set `true` *only* when origin accepts traffic exclusively from Cloudflare |
| `SEATRUSH_ORIGIN` | `RENDER_EXTERNAL_URL` / localhost | Base URL used in confirmation emails and verification links |
| `RAZORPAY_KEY_ID` / `RAZORPAY_KEY_SECRET` / `RAZORPAY_WEBHOOK_SECRET` | Optional (local simulator fallback) | Enables Razorpay **test mode** (`rzp_test_*`); live keys blocked in demo build |
| `SEATRUSH_TEST_STAFF` / `SEATRUSH_ADMIN_KEY` / `SEATRUSH_GATE_KEY` | `false` | Seeds local demo `ADMIN`/`STAFF` accounts (keys ≥ 32 chars) |
| `SEATRUSH_MAIL_FROM` / `SEATRUSH_MAIL_TO` + Spring Mail props | Optional | Enables SMTP delivery (restricted to `SEATRUSH_MAIL_TO` in demo build) |
| `SEATRUSH_OWNER` / `SEATRUSH_SUPPORT` | Optional | Initial admin email on verified signup/OAuth2 and `/contact` email |

---

## Demo Limitations & Production Scaling Roadmap

SeatRush currently runs as a **zero-cost single-container demo** (Render Free + Neon Free) and is intentionally transparent about what separates a portfolio build from a high-traffic national launch:

1. **Multi-instance live updates & sessions:** Replace the in-memory `BookingFeed` (128 SSE viewer cap) and JDBC `spring_session` lookups with **Redis / Valkey** Pub/Sub and Redis-backed sessions + shared rate limits; push seat deltas instead of triggering inventory refetches.
2. **Database & connection scaling:** Raise Hikari pool size, deploy **PgBouncer**, add pagination to `/api/shows` and `/api/gate/shows`, move event posters/uploaded covers from PostgreSQL `bytea` to **Cloudflare R2** (`$0` egress) with WebP/AVIF `srcset`, and slow down/replace 4 s admin polling.
3. **India-region zero-cost infrastructure:** Move from sleeping Render/Singapore + scale-to-zero Neon to an **Oracle Cloud Always Free** ARM VM in Mumbai/Hyderabad (2 OCPUs, 12 GB RAM, 200 GB disk) fronted by **Cloudflare Pages/CDN** and a **Cloudflare Worker virtual waiting room** for high-demand concert drops.
4. **Real-money launch requirements:** Scope `ORGANIZER` accounts to owned events (`owner_id`), enable multi-recipient transactional email (**Brevo**/**Resend**) with durable retry queues instead of `DiscardPolicy`, enable verified accounts + password recovery, allow `rzp_live_*` keys via explicit production profile, push `GuideCatalogue` filtering into SQL instead of loading all open seats per request, store offline tickets in **IndexedDB**, and embed Unicode fonts in `pdf-lib` receipts for regional scripts and `₹`.

---

## Deeper Documentation

- [Architecture & API Contract](docs/architecture.md)
- [Booking Engine & Concurrency Tests](docs/booking.md)
- [Checkout, Razorpay Verification & Recovery](docs/payments.md)
- [QR Tickets, Email Outbox & Gate Scanner](docs/tickets.md)
- [Local MiniLM AI Guide](docs/guide.md)
- [Admin Dashboard & Reporting](docs/admin.md)
- [Operations, CI & Security Runbook](docs/operations.md)
- [Image Credits](docs/images.md)

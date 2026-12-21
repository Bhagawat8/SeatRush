# SeatRush

Discover movies, concerts, sports, theatre, comedy and workshops in Pune and Mumbai. Search by venue, compare show times and prices, and save favorites to your account.

**Phase 7** adds [Ask SeatRush](docs/guide.md), personalized recommendations and natural-language search. MiniLM runs locally with the Spring Boot app. No model API key or paid service is required. Try checkout with the simulator or [Razorpay test mode](docs/payments.md).

![SeatRush search and ticket suggestions](docs/assistant.jpg)

## Try it

Open [SeatRush](http://127.0.0.1:5173) while both servers are running. Choose Pune, filter by Movies and open Beyond Orbit. Create a demo account using a test email and a unique password of at least 12 characters. Save the movie and refresh to check your saved list.

1. Try **Ask AI** and enter **Hindi movies for two under ₹600 total**. Follow up with **After 6 pm** and review the suggested seats. For regular discovery, filter for English, IMAX 3D and evening screenings. Each card shows the lowest price among matching shows.
2. Open [Beyond Orbit in Pune](http://127.0.0.1:5173/events/orbit?city=Pune) to compare three theatres. Pick a date and time to review your plan.
3. Copy the link with Share or download a calendar reminder. Anyone opening a localhost link needs the same running local demo. Calendar reminders and shared links do not reserve seats.
4. Pick **Choose seats**, select up to six seats, then hold them for five minutes. For a concert, try **Select tickets** instead. Open the same time in a private window to watch live updates.
5. Continue to checkout. Apply **RUSH10**, simulate a failure and resume from **My bookings** before the timer ends. Simulate success, select **Open digital tickets** and download a pass.
6. Follow the [staff scanner walkthrough](docs/tickets.md) to scan the same pass twice. You can also cancel an unused booking before showtime to see the test refund and the seats reopen.

7. Open [Admin](http://127.0.0.1:5173/admin), sign in, and use the separate private key from `.local/admin-key` on Windows. Watch a hold appear from a second browser tab. See the [dashboard walkthrough](docs/admin.md).

[AI guide](docs/guide.md) · [Admin dashboard](docs/admin.md) · [Checkout preview](docs/checkout.jpg) · [QR tickets and email](docs/tickets.md) · [Checkout setup and recovery](docs/payments.md) · [Interactive seat map](docs/booking.jpg) · [Booking engine and concurrency tests](docs/booking.md) · [Desktop discovery](docs/discovery.jpg) · [Mobile showtimes](docs/mobile-showtimes.jpg)

## Windows quick start

Run commands from the repository root. Use Node 24, JDK 21 and PowerShell. The prepared local checkout already has a portable JDK under `.tools`, a PostgreSQL 17 binary and frontend dependencies. Skip the installation commands on that checkout.

For a fresh Windows x64 clone, set JAVA_HOME to your JDK 21 folder and install dependencies once.

```powershell
npm.cmd install --prefix .tools @embedded-postgres/windows-x64@17.12.0-beta.19
npm.cmd ci --prefix frontend
```

In the first PowerShell terminal, start the private development database, run backend tests and launch the API.

```powershell
.\scripts\start-api.ps1
```

In a second terminal, start the web app.

```powershell
npm.cmd run dev --prefix frontend
```

The web app listens on 127.0.0.1 port 5173, the API on 8080 and the database on 55432. Stop the two foreground processes with Ctrl+C. Stop PostgreSQL separately with `.\scripts\local-db.ps1 -Stop`. The local database and its generated password remain in the ignored `.local` directory.

## Alternative setup with Docker Compose

Use this option instead of the portable database. With Java 21, Node 24, OpenSSL and Docker Compose installed, run the following in a POSIX shell. Keep DB_PASSWORD in the same shell for restarts of the persistent volume.

```sh
export DB_PASSWORD="$(openssl rand -hex 24)"  # generate once and keep locally for this volume
export SPRING_PROFILES_ACTIVE=demo
export SEATRUSH_ADMIN_KEY="$(openssl rand -hex 32)"  # share this variable with the frontend test shell
export SEATRUSH_GATE_KEY="$(openssl rand -hex 32)"  # share this variable with the frontend test shell
docker compose up -d --wait db
cd backend
./mvnw -B verify
java -jar target/seatrush-*.jar
```

In another terminal, run `cd frontend && npm ci && npm run dev`. Use a dedicated database for the demo. The demo calendar stops shifting shows once a reservation exists. A new schedule is added on startup after the previous run ends.

## Checks

- **Backend** runs 33 tests against PostgreSQL during Maven verify, using the seatrush_test schema. Use a dedicated local database.
- **Frontend** runs `npm run lint` and `npm run build` from frontend for linting, TypeScript checks and the production bundle.
- **Browser** runs fourteen scenarios with `npm test` from frontend with Chrome installed and the demo API running in local simulator mode. Playwright starts Vite if needed and creates test accounts and sample checkout records. Staff tests use the generated gate and admin key files or their matching environment variables. Each run consumes one demo concert place and leaves a test event archived with its show removed.
- **Health** is available at [the local health endpoint](http://127.0.0.1:8080/actuator/health).

## Repository map

| Path | Purpose |
| --- | --- |
| frontend | React, TypeScript, Vite and Playwright |
| backend | Spring Boot, Spring Security, JDBC, Flyway, local MiniLM inference and JUnit |
| scripts | Windows development startup and database lifecycle |
| compose.yaml | Alternative PostgreSQL development service |
| docs | [Architecture and API](docs/architecture.md) and [image sources](docs/images.md) |

This is a local development demo. See the architecture notes for the work needed before public deployment.

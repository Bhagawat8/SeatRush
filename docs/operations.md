# Running SeatRush

SeatRush ships as one non-root Java container and one PostgreSQL database. React assets live in the Spring Boot JAR, so the API, cookies, live seat updates and frontend use the same origin. The default image uses the showcase profile, fictional events, local MiniLM, simulated checkout and private email previews. Use a dedicated demo database.

## Start locally

On Windows run `.\scripts\start-docker.ps1` from the repo root with Docker Desktop running. Open [the app](http://127.0.0.1:18080). Run with `-Stop` to stop both containers. The script uses the Compose project seatrush8, port 18080 for the app and port 55433 for PostgreSQL. Both bind to loopback. The volume persists across restarts. Keep the generated database password in .local/p8-password. The separate admin and scanner keys are in .local/p8-admin and .local/p8-gate. Sign in with a test account before entering a staff key. Never post these values or dump the resolved Compose configuration.

On other platforms, create an ignored environment file once from a POSIX shell with OpenSSL.

```sh
(umask 077 && set -C && {
  printf 'DB_PASSWORD=%s\n' "$(openssl rand -hex 32)"
  printf 'SEATRUSH_ADMIN_KEY=%s\n' "$(openssl rand -hex 32)"
  printf 'SEATRUSH_GATE_KEY=%s\n' "$(openssl rand -hex 32)"
  printf 'DB_PORT=55433\n'
} > .env.docker)
docker compose --env-file .env.docker -p seatrush8 --profile full up --build --wait
docker compose --env-file .env.docker -p seatrush8 --profile full stop
```

Run the stop command only when finished. The Docker build context admits source, assets and build manifests. The runtime excludes source tools, runs as UID 10001 and caps the JVM heap at 192 MiB. Compose limits the app to 512 MiB, drops Linux capabilities, sets a read-only root filesystem and provides temporary space for Tomcat and the ONNX native library. Only local Compose disables Secure cookies over loopback HTTP. For other hosts keep the default Secure cookie and terminate HTTPS at the edge.

## Verify a release

- Run `node scripts/smoke.mjs` with Node 24 against the local stack. This checks health, frontend routing, JavaScript, headers, session cookies, catalogue and private routes. Pass a full HTTPS origin to check an authorized hosted demo.
- Run `.\scripts\start-docker.ps1 -TestBrowser` on Windows with Chrome and frontend dependencies installed. The browser suite writes sample accounts, sales and tickets. It accepts only a local loopback target. Use fresh demo data for repeatable tests.
- GitHub Actions runs on pull requests to main, pushes to main and manual dispatch. A Linux runner uses a disposable PostgreSQL volume and generated staff keys. It verifies the API, builds the image, checks non-root execution, runs release checks, lint, a production npm audit and browser tests. No hosting credentials are used. The job has an 18-minute timeout and superseded runs are cancelled. For private repos, monitor [included GitHub Actions usage](https://docs.github.com/en/billing/concepts/product-billing/github-actions) and block paid overages in billing settings.

## Monitor and recover

| Signal | What to do |
| --- | --- |
| /actuator/health/liveness | A failed check means the process cannot serve the probe. Inspect startup logs, memory and restart count. |
| /actuator/health/readiness | Includes PostgreSQL. On HTTP 503, pause routing, check database reachability, credentials and Flyway logs. Restore connectivity and check for HTTP 200 before resuming traffic. |
| Admin → Overview → Service health | Review completed API calls, mean duration, 5xx responses, rate limits, heap and uptime. Counts reset on restart and exclude live streams from latency. The dashboard uses the existing staff authorization and refreshes every four seconds. |
| Container output | The showcase profile writes structured JSON to stdout. Inspect with `docker logs --tail 50 seatrush8-app-1`. Keep raw logs private. Use `docker stats --no-stream seatrush8-app-1` for total memory, including the AI runtime. |

Public probes expose status only. Other Actuator endpoints are denied. Per-address limits reset each minute. Registration and login each allow 15 requests, AI allows 60, holds allow 30, and staff routes share 90. HTTP 429 includes Retry-After. The limiter uses the server's resolved address, with bounded in-process storage. Configure forwarding only behind a trusted proxy. Test the real client address before opening access. Multi-instance deployments need shared rate limits, sessions and seat update delivery.

To exercise a database outage, stop only the disposable Compose database, check liveness stays at 200 and readiness changes to 503, then restart the database and rerun smoke checks. Avoid this drill on a shared system. For a failed release, restore the previous known-good image if compatible with the current schema. Otherwise ship a forward migration or restore a verified backup into a separate database. Never edit an applied migration. Sessions expire on restart. Persisted tickets and reservations remain in PostgreSQL.

## Optional future deployment

The repository includes a [Render Blueprint](../render.yaml). Pushing code alone provisions nothing. If enabled later, it requests one free Docker service in Singapore with [deployment after CI passes](https://render.com/docs/deploys) and readiness checks. Render rebuilds the checked commit. Generate separate staff keys through the Blueprint. Set DB_URL to a JDBC PostgreSQL URL, DB_USER and DB_PASSWORD through the host secret settings. Use a dedicated direct endpoint with TLS certificate verification, for example `jdbc:postgresql://HOST/neondb?sslmode=verify-full&sslrootcert=/etc/ssl/certs/ca-certificates.crt`. Keep credentials out of the URL. Verify database TLS and run the HTTPS smoke check after provisioning.

[Render Free](https://render.com/docs/free) can sleep after 15 idle minutes. [Neon Free](https://neon.com/pricing) has compute, storage and transfer limits. Polling, scheduled jobs and health checks can keep a database active. Check available allowances and disable paid overages before enabling hosting. No always-on guarantee is assumed.

Real ticket sales require separate production inventory, verified accounts and recovery, production payments, durable email, per-staff identities, least-privilege database roles, external alerting, tested restores and load tests. Keep this build limited to a portfolio demo.

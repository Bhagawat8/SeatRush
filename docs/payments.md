# Test checkout and refunds

## Demo in two minutes

Use the [local setup](../README.md) with the demo profile and no gateway keys. Hold tickets, continue to checkout and apply **RUSH10** for 10% off. Choose **Simulate failure**. Open **My bookings**, resume the order while the timer is running and choose **Simulate success**. Refresh to check the confirmation. Cancel before showtime and watch the seats reopen in a second browser.

The simulator runs locally with fictional payments. No real payment information is collected. The demo permits a full cancellation before showtime only while every ticket remains unused. Older Phase 3 bookings have no payment record and remain visible in their show inventory.

## Connect Razorpay test mode

1. Obtain a test key pair in the Razorpay Dashboard. Use test mode and automatic capture for this demo. See the [Standard Checkout integration guide](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/).
2. In the repository root create the ignored file `.local/razorpay.properties`. Put the two settings below on separate lines and replace both placeholders. Alternatively supply them as backend environment variables. Keep secrets out of Vite, Git, logs and screenshots.

```properties
RAZORPAY_KEY_ID=rzp_test_REPLACE
RAZORPAY_KEY_SECRET=REPLACE
```

3. Restart the API from the backend directory or use the Windows start script. Sign in again and create a **new** hold. The checkout should display **Razorpay test mode**. The browser receives the public key ID only. An incomplete key pair or a live key ID prevents startup.
4. Use Razorpay's test data in the hosted popup. Try dismissing the popup, then retry and complete a test payment. Check that the reference and captured amount match the test dashboard. Cancel it in **My bookings**. Check the payment and refund IDs against the dashboard. Use **Check status** for a pending refund.
5. For optional notifications, configure a separate `RAZORPAY_WEBHOOK_SECRET` on the server and register a publicly reachable HTTPS endpoint ending in `/api/payments/webhook` for payment capture, failure and refund events. Follow [Razorpay webhook validation](https://razorpay.com/docs/webhooks/validate-test/). Local development works without a public endpoint.

Run the browser suite with both API keys unset and the demo API restarted. The backend tests use a local HTTP server to exercise signature validation, provider requests, failure recovery and refunds. The browser suite also substitutes the hosted popup and its API responses for one test. These checks do not establish connectivity to a merchant account.

## Guarantees and limits

- The server takes prices from the held items in paise. The first checkout fixes the discount. Retrying uses the same stored order. Only the hold owner can read or change it.
- The API verifies the checkout signature against the stored order ID, then fetches the payment and checks its ID, order, currency, amount and capture status. Authorization alone leaves the booking unconfirmed. Signed webhooks only schedule an independent status check.
- A worker checks unresolved Razorpay orders for seven days with decreasing frequency, even after a browser disconnect. It runs while the API is up. Later payments require a manual status check. Verification after a hold expires or is released queues a full refund and never removes another buyer's seats.
- A cancellation releases the whole booking and records the refund request in one database transaction. Retries after an uncertain [refund response](https://razorpay.com/docs/api/refunds/create-normal/) reuse the same idempotency key. Once a refund ID exists, SeatRush checks that refund. A confirmed failure enables an explicit retry with a new key. Pending refunds are retried independently of the seven-day payment window.
- This demo handles SeatRush-initiated full refunds. Partial refunds, manual dashboard changes, disputes and live payments are outside its scope. Before real use, add provider reconciliation reports, operator alerts and abuse controls.

## HTTP routes

Browser routes below require sign-in. Send `X-CSRF-TOKEN` on POST. The ID is the hold UUID. Responses contain the current order unless specified.

| Method | Path | Purpose |
| --- | --- | --- |
| GET | /api/checkout/config | Mode and public key ID |
| GET | /api/checkout | Account checkout history |
| POST | /api/checkout/{id} | Start or resume with an optional coupon in a JSON object |
| POST | /api/checkout/{id}/verify | Submit the three signed Razorpay checkout fields |
| POST | /api/checkout/{id}/simulate | Local demo only, with a boolean success field |
| POST | /api/checkout/{id}/sync | Recover payment or refund status |
| POST | /api/checkout/{id}/cancel | Cancel an unused booking before the show starts |
| POST | /api/checkout/{id}/retry-refund | Retry a failed refund |

The separate `POST /api/payments/webhook` endpoint validates the raw body against `X-Razorpay-Signature` in place of a user session.

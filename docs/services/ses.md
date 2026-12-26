# Amazon SES

**Phase 4 — implemented.** The notification worker sends an order status email for each unique `order.status.changed` SNS event. Email delivery is made idempotent by writing an `email:<eventId>` worker receipt in the same transaction after the send. Floci captures local messages so they can be inspected without leaving the machine.

## Implemented behavior

- **Worker path:** `NotificationWorkConsumer` receives raw SNS events from `notification-work`, calls `NotificationService.process`, which skips duplicate receipts and invokes `SesMailer`.
- **Mailer:** sends from `SES_FROM_ADDRESS` to `SES_TO_ADDRESS`; subject/body include the order ID, status, and event ID. SDK calls use the Resilience4j `ses` circuit breaker.
- **Local provisioning:** verifies both default identities at startup in the `local` profile.
- **Capture inspection:** `GET /dev/dashboard/ses` lists verified identities and parses messages from `{AWS_ENDPOINT_URL}/_aws/ses`, including subjects, recipients, text/HTML bodies, and timestamps.
- **Test email:** `POST /dev/dashboard/ses/probe` sends a custom subject/message to the requested recipient or the default address.

## Configuration

| Environment variable | Default | Purpose |
| --- | --- | --- |
| `SES_FROM_ADDRESS` | `sender@example.com` | Verified sender identity |
| `SES_TO_ADDRESS` | `buyer@example.com` | Default recipient / notification target |
| `MESSAGING_ENABLED` | `true` | Enables worker delivery |

Order confirmation flows in the `local` profile use the SES emulator at the configured endpoint; real AWS uses the SDK credential chain without an endpoint override. `Phase4FlociIntegrationTest` verifies that order events produce captured SES emails and that duplicates are ignored. [Floci SES](https://github.com/floci-io/floci/blob/main/docs/services/ses.md)

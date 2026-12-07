# PayFlow

PayFlow is a Spring Boot payment orchestration API. It selects an eligible
payment provider, creates a hosted checkout, verifies provider callbacks, and
stores payment state in PostgreSQL. The current integrations are PayPal and
Razorpay.

## Live API

[Open PayFlow Swagger UI](https://payflow-rp5x.onrender.com/swagger-ui/index.html#/)

## Features

- Automatic provider selection by enabled status, amount range, currency, and
  payment method.
- Provider ranking using normalized cost, availability, latency, and success
  rate metrics, weighted by an optional client preference.
- PayPal order and Razorpay payment-link checkout, with provider-side payment
  verification before marking payments successful.
- Idempotent payment creation and database-backed protection against duplicate
  requests.
- Guarded payment lifecycle with concurrent verification and cancellation
  handling.
- Safe provider failover and a per-provider circuit breaker.
- PostgreSQL persistence with Flyway migrations and a pluggable database
  connection interface.
- Docker image for deployment services such as Render.

## Providers

Provider eligibility and performance data are stored in PostgreSQL. Flyway
seeds the following initial provider catalog:

| ID | Provider | Currencies | Payment methods | Seeded amount range |
| --- | --- | --- | --- | --- |
| `101` | PayPal | USD, EUR, GBP | Credit card, debit card, digital wallet | 0.01–1,000,000 |
| `102` | Razorpay | INR, USD, EUR, GBP | Credit card, debit card, UPI, net banking, bank transfer, digital wallet, buy now pay later | 0.01–1,000,000 |

The available currency codes are `INR`, `USD`, `EUR`, and `GBP`. Payment
methods are `CREDIT_CARD`, `DEBIT_CARD`, `UPI`, `NET_BANKING`,
`BANK_TRANSFER`, `DIGITAL_WALLET`, and `BUY_NOW_PAY_LATER`.

## Payment lifecycle

| Status | Meaning |
| --- | --- |
| `CREATED` | Initial state assigned to a new payment request before processing begins. |
| `PROCESSING` | A provider checkout or verification operation is in progress. |
| `PENDING` | Checkout exists; the customer or provider still needs to complete payment. |
| `SUCCESS` | The provider confirmed successful payment. |
| `FAILED` | Payment failed or initiation could not safely continue. |
| `CANCELLED` | The customer cancelled checkout. |
| `UNKNOWN` | The provider outcome is ambiguous and needs reconciliation. |

Successful checkout creation moves a payment to `PENDING`. Verification can
move it to `SUCCESS`, `FAILED`, or back to `PENDING` while the provider reports
an incomplete payment. `SUCCESS`, `FAILED`, and `CANCELLED` are terminal.
`UNKNOWN` can be verified later when the provider reference is available.

### Idempotency and concurrency

Both payment-creation endpoints require an `Idempotency-Key` header. Reuse the
same key for retries of the same operation. PayFlow stores a fingerprint of
the route and payment request, returns the existing payment for a matching
retry, and returns `409 Conflict` if the key is reused with different request
data. A retry while creation is still running returns the current payment with
HTTP `202`.

The database enforces key uniqueness. Payment reservations are stored before
provider calls, and verification/cancellation lock the payment row while
changing its state. If a provider result is ambiguous, do not retry using a new
key; check the payment state and reconcile the provider result first.

## API endpoints

Base path: `/api/payments`

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/payments/providers` | List configured providers and IDs. |
| `POST` | `/api/payments` | Rank eligible providers and create checkout automatically. Requires `Idempotency-Key`. |
| `POST` | `/api/payments/providers/{providerId}` | Create checkout with one provider, bypassing ranking. Requires `Idempotency-Key`. |
| `POST` | `/api/payments/providers/{providerId}/verify` | Verify a payment with the specified provider. |
| `GET` | `/api/payments/{paymentId}` | Fetch the saved payment status. |
| `GET` | `/api/payments/paypal/return?token=...` | Capture and verify the PayPal order after customer approval. |
| `GET` | `/api/payments/paypal/cancel?token=...` | Record customer cancellation for a PayPal order. |
| `GET` | `/api/payments/razorpay/return?...` | Verify the Razorpay payment-link callback and signature. |

The Razorpay return endpoint expects `razorpay_payment_link_id`,
`razorpay_payment_link_reference_id`, `razorpay_payment_link_status`,
`razorpay_payment_id`, and `razorpay_signature` query parameters. These return
URLs must be reachable by the customer’s browser.

For manual verification, `POST /api/payments/providers/102/verify` accepts the
same Razorpay values in JSON form:

```json
{
  "providerReference": "plink_example",
  "providerPaymentId": "pay_example",
  "signature": "provider_signature",
  "paymentLinkReferenceId": "merchant_reference",
  "paymentLinkStatus": "paid"
}
```

For PayPal, the verification request needs `providerReference` with the PayPal
order ID. The customer return endpoint handles this automatically.

### Create a payment

Requests accept a positive amount with at most two decimal places, a supported
currency, and a supported payment method. `clientPreference` is optional. Each
weight must be between 0 and 100; at least one weight must be greater than
zero. The weights do not need to sum to 100.

```sh
curl -X POST 'https://payflow-rp5x.onrender.com/api/payments' \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-123' \
  -d '{
    "amount": 25.50,
    "currency": "INR",
    "paymentMethod": "UPI",
    "clientPreference": {
      "cost": 70,
      "availability": 10,
      "latency": 10,
      "rateOfSuccess": 10
    }
  }'
```

The response includes `paymentId`, `providerId`, `providerReference`,
`merchantReference` when supplied by the provider, `status`, `message`, and
`redirectUrl`. Open `redirectUrl` to complete checkout, then poll
`GET /api/payments/{paymentId}` for the saved status.

When `clientPreference` is omitted, the router applies equal weights. It
normalizes the stored provider metrics and orders eligible providers by their
weighted score. If the top provider fails in a way known to be safe to retry,
automatic routing tries the next ranked provider. It stops on ambiguous
provider outcomes to avoid creating duplicate checkouts. Direct-provider
requests do not fail over to a different provider.

### Errors

API errors return a JSON object with `timestamp`, `status`, `error`, `code`,
`message`, and `path` fields. Common HTTP statuses are:

| Status | Error code | Meaning |
| --- | --- | --- |
| `400` | `INVALID_REQUEST`, `PAYMENT_VALIDATION_FAILED` | Invalid or incomplete request. |
| `404` | `RESOURCE_NOT_FOUND` | Payment or configured provider was not found. |
| `409` | `PAYMENT_STATE_CONFLICT`, `PAYMENT_DATA_CONFLICT` | Idempotency key conflict or invalid state transition. |
| `422` | `PAYMENT_NOT_SUPPORTED` | No provider supports the requested currency, amount, and method. |
| `501` | `PROVIDER_OPERATION_UNSUPPORTED` | The provider does not implement the requested operation. |
| `502` | `PAYMENT_PROVIDER_FAILURE` | Provider call failed with an ambiguous outcome. |
| `503` | `PAYMENT_PROVIDER_UNAVAILABLE`, `NO_PAYMENT_ROUTE_AVAILABLE`, `DATABASE_UNAVAILABLE` | Provider, route, or database is unavailable. |
| `500` | `INTERNAL_ERROR` | Unexpected server error. |

## Routing resilience

Automatic routing follows the provider ranking. Failover occurs only when the
provider error is marked safe to retry. Each provider has an in-memory circuit
breaker: after three provider failures it opens for 30 seconds, then allows one
probe call. A successful probe closes the breaker. Configure the threshold and
open duration with `PAYFLOW_ROUTING_CIRCUIT_BREAKER_FAILURE_THRESHOLD` and
`PAYFLOW_ROUTING_CIRCUIT_BREAKER_OPEN_DURATION` (for example, `PT30S`).
Circuit-breaker state is per application instance.

## Configuration

The app expects PostgreSQL and provider settings from environment variables.
Passwords and API secrets should be configured as deployment secrets and kept
out of source control. Locally, provider credentials can also be loaded from
`secrets.properties`; use `secrets.properties.example` as a template.

| Variable | Purpose | Default |
| --- | --- | --- |
| `DATABASE_PROVIDER` | Database plugin ID. | `postgres` |
| `DATABASE_URL` | JDBC connection URL. `DB_URL` is also accepted. | Supabase session pooler URL below |
| `DB_USERNAME` | PostgreSQL user. | `postgres.rahrvjzdjymugroctglw` |
| `DB_PASSWORD` | PostgreSQL password. | Empty; set this value |
| `DB_POOL_MAX_SIZE` | Hikari maximum pool size. | `10` |
| `DB_POOL_MIN_IDLE` | Hikari minimum idle connections. | `2` |
| `DB_CONNECTION_TIMEOUT_MS` | Connection timeout in milliseconds. | `30000` |
| `DB_DRIVER_CLASS_NAME` | JDBC driver class. | `org.postgresql.Driver` |
| `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` | Razorpay credentials. | Empty |
| `RAZORPAY_CALLBACK_URL` | Public Razorpay return endpoint. | Localhost callback |
| `PAYPAL_CLIENT_ID`, `PAYPAL_CLIENT_SECRET` | PayPal credentials. | Empty |
| `PAYPAL_ENVIRONMENT` | PayPal environment (`sandbox` or `production`). | `sandbox` |
| `PAYPAL_RETURN_URL`, `PAYPAL_CANCEL_URL` | Public PayPal return and cancel endpoints. | Localhost callbacks |
| `PORT` | HTTP port selected by the deployment service. | `8080` |

The default Supabase connection is the shared session pooler:

```text
DATABASE_URL=jdbc:postgresql://aws-1-ap-south-1.pooler.supabase.com:5432/postgres?sslmode=require
DB_USERNAME=postgres.rahrvjzdjymugroctglw
```

Override the URL and username with the values from Supabase’s Connect panel if
you use a different project or pooler. The password is supplied separately in
`DB_PASSWORD`.

## Database and migrations

`PostgresDatabasePlugin` creates a Hikari connection pool shared by Flyway and
Spring Data JPA. Flyway manages the schema; Hibernate validates it at startup.
Flyway baselines existing non-empty schemas at version zero before applying
migrations.

- `V1` creates provider, provider capability, performance, and payment tables.
- `V2` adds the merchant reference.
- `V3` seeds PayPal, Razorpay, their initial capabilities, and routing metrics.
- `V4` adds lifecycle/idempotency fields and the unique idempotency index.

`DatabasePlugin` is the extension point for another database connection type.
Add a Spring bean implementing the interface and select it with
`DATABASE_PROVIDER`; payment routing and repository code continue to use the
shared `DataSource`.

## Run locally

Requirements: Java 25, Maven, PostgreSQL 14 or later, and provider sandbox
credentials for payment flows. The `src/test` tree currently contains only
placeholder files; automated tests have not been added yet.

```sh
export DATABASE_PROVIDER=postgres
export DATABASE_URL='jdbc:postgresql://aws-1-ap-south-1.pooler.supabase.com:5432/postgres?sslmode=require'
export DB_USERNAME=postgres.rahrvjzdjymugroctglw
export DB_PASSWORD='your_database_password'
mvn spring-boot:run
```

Local Swagger UI: <http://localhost:8080/swagger-ui.html>

## Docker and Render deployment

The root `Dockerfile` builds with Maven/Java 25 and runs the packaged JAR in a
Java 25 JRE image as a non-root user. The app listens on the supplied `PORT`,
or `8080` when `PORT` is unset. `.dockerignore` keeps build output, credentials,
and local IDE files out of the image.

```sh
docker build -t pay-flow .
docker run --rm -p 8080:8080 -e DB_PASSWORD pay-flow
```

For Render, build from the repository root using the Dockerfile. Configure
`DB_PASSWORD` and provider credentials in the service’s environment settings.
Set the public callback URLs to the deployed host, for example:

```text
PAYPAL_RETURN_URL=https://payflow-rp5x.onrender.com/api/payments/paypal/return
PAYPAL_CANCEL_URL=https://payflow-rp5x.onrender.com/api/payments/paypal/cancel
RAZORPAY_CALLBACK_URL=https://payflow-rp5x.onrender.com/api/payments/razorpay/return
```

The Supabase session pooler supports IPv4 deployment networks. The pooler host
and username are project-specific; use the values shown in Supabase’s Connect
panel when deploying to a different project.

## Project layout

```text
src/main/java/com/payflow/
  config/                 OpenAPI configuration
  controller/             REST endpoints and API error mapping
  domain/model/           Payment, provider, currency, and method enums
  dto/                    API responses and routing preferences
  entity/                 JPA persistence entities
  exception/              Typed application exceptions
  infrastructure/
    database/             DataSource plugin and PostgreSQL implementation
    payment/               PayPal and Razorpay integrations
  repository/             Spring Data repositories
  request/                Validated payment request
  routing/                Provider adapter contract and registry
  service/                Lifecycle, routing, ranking, and circuit breaker
src/main/resources/db/migration/
                           Versioned Flyway SQL migrations
```

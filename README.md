# PayFlow

PayFlow is a backend payment orchestration service built with Spring Boot. It
selects an eligible provider, ranks providers using client weights and stored
performance data, creates a hosted checkout with PayPal or Razorpay, and keeps
the resulting payment status in PostgreSQL.

## Requirements

- Java 25
- Maven
- PostgreSQL 14 or later
- Sandbox credentials for the payment providers you want to exercise

## Configure and run

The default database connection targets the Supabase PostgreSQL project over
SSL. Set the real database password in `DB_PASSWORD`; do not put it in source
control. The JDBC URL, username, and password can each be overridden with
`DATABASE_URL`, `DB_USERNAME`, and `DB_PASSWORD`. A local `secrets.properties`
file is also supported for provider credentials; copy
`secrets.properties.example` and replace its placeholder values. Keep that
file out of version control.

```sh
export DATABASE_PROVIDER=postgres
export DATABASE_URL='jdbc:postgresql://db.rahrvjzdjymugroctglw.supabase.co:5432/postgres?sslmode=require'
export DB_USERNAME=postgres
export DB_PASSWORD='your_actual_supabase_database_password'
export RAZORPAY_KEY_ID=your_razorpay_key_id
export RAZORPAY_KEY_SECRET=your_razorpay_key_secret
export PAYPAL_CLIENT_ID=your_paypal_client_id
export PAYPAL_CLIENT_SECRET=your_paypal_client_secret
mvn spring-boot:run
```

## Docker deployment

The root `Dockerfile` builds the application with Maven and Java 25, then runs
the packaged jar in a smaller Java 25 runtime image as a non-root user. It
listens on `PORT` when a deployment service provides one, and otherwise on
port `8080`.

Build and run locally:

```sh
docker build -t pay-flow .
docker run --rm -p 8080:8080 \
  -e DB_PASSWORD \
  pay-flow
```

Configure `DB_PASSWORD` and any payment provider credentials in the deployment
service's environment settings. Override `DATABASE_URL` and `DB_USERNAME` if
needed. Set `PAYPAL_RETURN_URL`, `PAYPAL_CANCEL_URL`, and
`RAZORPAY_CALLBACK_URL` to public URLs for the deployed service. The default
Supabase direct connection requires IPv6 support or an IPv4 add-on; use the
project's session pooler URL through `DATABASE_URL` if the deployment network
is IPv4-only.

Flyway creates and versions the schema and seeds the initial provider catalog.
Hibernate validates the migrated schema at startup. Existing non-empty local
schemas are baselined at version zero so the included migrations can add the
merchant reference column and indexes.

Open Swagger UI at `http://localhost:8080/swagger-ui.html`.

## Payment flow

Payment creation requires an `Idempotency-Key` header. Reuse the same key when
retrying the same request; PayFlow returns the original payment instead of
creating another provider checkout. Reusing a key with different payment data
returns `409 Conflict`. If a matching request is still running, the retry
returns the payment with `PROCESSING` status and HTTP `202`.

1. Call `POST /api/payments` to route automatically, or
   `POST /api/payments/providers/101` for PayPal or
   `POST /api/payments/providers/102` for Razorpay.
2. Open the returned `redirectUrl` in a browser to complete hosted checkout.
3. The provider redirects to the configured return endpoint. PayFlow verifies
   the payment with the provider API before changing the stored status.
4. Poll `GET /api/payments/{paymentId}` for the backend payment status.

Payments move through `CREATED` and `PROCESSING` before reaching `PENDING`.
Verification moves them to `SUCCESS` or `FAILED`; customer cancellation is
`CANCELLED`. `UNKNOWN` records an ambiguous provider outcome that requires
reconciliation. Terminal states cannot be changed by later callbacks.

Automatic routing tries the ranked providers in order when a failure is known
to be safe to retry. An ambiguous provider result stops failover to avoid
creating a second checkout. Each provider has a circuit breaker: after three
provider failures it pauses calls for 30 seconds, then allows one probe call.
Configure these defaults with
`PAYFLOW_ROUTING_CIRCUIT_BREAKER_FAILURE_THRESHOLD` and
`PAYFLOW_ROUTING_CIRCUIT_BREAKER_OPEN_DURATION` through Spring's relaxed
configuration binding for `payflow.routing.circuit-breaker.failure-threshold`
and `payflow.routing.circuit-breaker.open-duration`.

Example request:

```json
{
  "amount": 25.50,
  "currency": "INR",
  "paymentMethod": "UPI",
  "clientPreference": {
    "cost": 70,
    "availability": 10,
    "latency": 10,
    "rateOfSuccess": 10
  }
}
```

`clientPreference` is optional; the service uses equal weights when it is
omitted. When supplied, each weight must be between 0 and 100 and at least one
must be greater than zero.

Set `RAZORPAY_CALLBACK_URL`, `PAYPAL_RETURN_URL`, and `PAYPAL_CANCEL_URL` to
URLs reachable by the customer’s browser when running outside a local demo.

## Database plugins

`DatabasePlugin` is the database connection extension point. The current
`PostgresDatabasePlugin` creates a pooled PostgreSQL `DataSource`; JPA
repositories and Flyway use that shared connection. Select it with
`DATABASE_PROVIDER=postgres`.

Supabase exposes PostgreSQL, so it can use this plugin directly by setting
`DATABASE_URL`, `DB_USERNAME`, and `DB_PASSWORD` to the Supabase connection
details (including the provider-required SSL mode). If a future database needs
custom connection setup, add a Spring bean implementing `DatabasePlugin` and
select its `providerId` with `DATABASE_PROVIDER`; repository and payment-flow
code do not need to change.

## Source layout

```text
src/main/java/com/payflow/
  config/                 OpenAPI configuration
  controller/             REST endpoints and API error mapping
  domain/model/           Payment and provider enums
  dto/                    API response and routing preference models
  entity/                 JPA entities
  exception/              Typed application exceptions
  infrastructure/
    database/             DataSource plugin contract and PostgreSQL plugin
    payment/               PayPal and Razorpay integrations
  repository/             Spring Data JPA repositories
  request/                Validated API requests
  routing/                Provider adapter contract and registry
  service/                Payment, eligibility, and ranking workflows
src/main/resources/
  db/migration/            Versioned PostgreSQL migrations
```

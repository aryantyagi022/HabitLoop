# Design decisions and trade-offs

## Case study trade-offs and how HabitLoop handles them

### 1. Multi-tenant integrations increase data-isolation and validation needs

- **Tenant in the token.** The JWT carries `tenantId`. Every service reads the tenant from the verified token, never from the request body. Top-level lookups (activities, challenges, connections, recommendations, analytics) are filtered by tenant and user. Child records such as logs, invites and feed items are only loaded after their parent has passed that check.
- **Tenant in the logs.** The tenant is also added to the logging MDC, so each log line shows `tenant=`.
- **Partner webhooks are authenticated per connection:**
  - `X-Partner-Signature: sha256=HMAC(secret, body)` is checked against the connection's own secret.
  - Invalid signatures are rejected with 401 and counted (`habitloop.webhook.rejected`).
- **Validation happens twice.** The Integration Service checks the payload shape. The `habitloop-event-normalizer` Lambda then:
  - validates the event,
  - normalises units and types,
  - and emits either `PartnerEventNormalized` or `PartnerEventRejected` with a reason.
- **Rejected events don't vanish.** They are stored with their status, so the user can see them on the Integrations page.

### 2. Event-driven ingestion needs idempotency and retries

| Where | Idempotency | Retry / failure handling |
|-------|-------------|--------------------------|
| Webhook → Integration Service | `Idempotency-Key` header (or `eventId`), unique per connection in RDS; a replay returns the original event | Partner can safely retry |
| EventBridge → Lambda | Lambda output is deterministic for the same input | 2 async retries, then on-failure destination `normalizer-dlq` |
| EventBridge → SQS | — | Rule retry policy: 10 attempts, 1 h max age |
| SQS → Activity Service | `processed_events` table keyed by `eventId`; duplicates ignored | Visibility timeout 30 s, 5 receives, then DLQ |
| SQS → Analytics Service | DynamoDB conditional writes (`attribute_not_exists(PK) OR occurredAt <= :o`) | Same queue → DLQ pattern |
| Alerting | — | `habitloop-dlq-messages` and `habitloop-queue-age` alarms |

The assumption is **at-least-once delivery**, so every consumer must be safe to run more than once.

### 3. Stronger network separation makes observability more important

- **Three tiers**, each with its own subnets, route table, security group and NACL:
  - Public: ALB and NAT.
  - App: ECS tasks.
  - Data: RDS, with no internet route.
- **Request tracing.** Every request gets an `X-Request-Id`, which is propagated between services and logged next to the tenant.
- **Centralised logs.** All logs go to CloudWatch with 3-day retention. Metric filters turn log lines into the metrics `AuthFailures` and `ServiceErrors`.
- **Dashboards and alarms.**
  - One dashboard covers ALB, ECS, SQS/DLQ, EventBridge, Lambda, RDS and DynamoDB.
  - 10 alarms report to SNS email.
  - An EventBridge rule reports ECS task stops, which covers service restarts.

## Architecture decisions

| Decision | Why | Cost of the decision |
|----------|-----|----------------------|
| 6 Spring Boot services, one PostgreSQL instance with one schema per service | Clear ownership; no service touches another's tables. One RDS instance keeps cost low | Shared blast radius for the DB instance. Each schema can move to its own instance later |
| DynamoDB for analytics | Write-heavy, key-based access (streaks, daily counts, cohorts). Conditional writes give idempotency | No ad-hoc SQL; access patterns must be designed up front (PK/SK) |
| EventBridge bus + SQS per consumer | Content-based routing via rules. Each consumer controls its own pace, retries and DLQ | More moving parts than direct REST calls |
| Lambda for normalisation | Stateless, bursty, pay per call. Scales independently of the services | Cold starts; separate deployment artifact |
| Synchronous REST only for reads (e.g. Recommendation → Analytics) | Recommendations need fresh data at request time | Coupling at read time; the caller handles timeouts |
| Recommendation accept calls the Activity Service to update the schedule | Simple and visible to the user | Not atomic across services. If the second call fails, the user sees an error and can retry. A saga or outbox would fix this |
| Static SvelteKit SPA on S3 + CloudFront | Cheapest global hosting; no Node server to run | SvelteKit server form actions need a server, so forms use progressive-enhancement Svelte actions on `<form>` that call the API. They handle validation and pending/error state on the client |
| Svelte 5 runes for state (`$state`, `$derived`) in `.svelte.ts` stores | Fine-grained reactivity without a store library. The dashboard updates after each log or device event | Svelte 5 only |
| Lit web components | Framework-agnostic and reusable outside SvelteKit | Typing props across the Svelte ↔ Lit boundary takes extra care |
| CLI scripts instead of Terraform | Every AWS call is visible and easy to explain; no state backend | No drift detection or plan step. The scripts are idempotent to make up for it |

## AWS cost vs resilience choices (demo budget)

| Choice | Saves | Production alternative |
|--------|-------|------------------------|
| One NAT gateway | ~$1/day | One NAT per AZ |
| Fargate Spot | ~70% compute | On-demand Fargate base + Spot burst |
| Single-AZ RDS, 1-day backups | ~50% DB | Multi-AZ, 7–35 day backups, deletion protection |
| CloudFront → ALB over HTTP | ACM certificate and domain | ACM certificate on an HTTPS:443 listener, origin protocol HTTPS-only |
| Container Insights off, 3-day logs | CloudWatch charges | Container Insights on, 30+ day retention |
| Gateway endpoints only | Interface endpoint hourly cost | Interface endpoints for ECR, Logs, Secrets Manager, so no NAT is needed |

**Why CloudFront → ALB over HTTP is still safe enough for the demo:**
- Browser → CloudFront is always HTTPS (TLS 1.2+).
- The ALB security group allows only CloudFront's origin-facing IP ranges (managed prefix list).
- Every ALB rule also requires the secret `X-Origin-Verify` header. Without it, the listener returns 403.
- RDS connections use `sslmode=require`.

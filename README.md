# HabitLoop

A multi-tenant habit platform: users track habits, join public or private challenges, connect wearables or partner apps,
see analytics and accept personalised timing recommendations.

Six Spring Boot microservices, a Python Lambda, and a SvelteKit SPA built on Lit web components.
The same code runs locally (Docker Compose + LocalStack) and on AWS (ECS Fargate, RDS, DynamoDB, EventBridge, Lambda, CloudFront).

**Live demo (AWS):** https://d2ubroswqm3tp6.cloudfront.net · API docs: https://d2ubroswqm3tp6.cloudfront.net/docs/

**Demo recording:** [Watch the demo video](https://nagarro-my.sharepoint.com/:v:/p/aryan_tyagi/IQDbVhLVygllRrHcddiQ5tvJAZqbn-G5RSH_4W2728vxk9U?nav=eyJyZWZlcnJhbEluZm8iOnsicmVmZXJyYWxBcHAiOiJPbmVEcml2ZUZvckJ1c2luZXNzIiwicmVmZXJyYWxBcHBQbGF0Zm9ybSI6IldlYiIsInJlZmVycmFsTW9kZSI6InZpZXciLCJyZWZlcnJhbFZpZXciOiJNeUZpbGVzTGlua0NvcHkifX0&e=6J3BFI)

| Deliverable | Where |
|---|---|
| Architecture overview | this file |
| Local setup (Docker Compose) | [docs/SETUP.md](docs/SETUP.md) |
| API docs (OpenAPI + Postman) | [docs/api/](docs/api/README.md) |
| User walkthrough | [docs/WALKTHROUGH.md](docs/WALKTHROUGH.md) |
| Network architecture diagram | [docs/architecture/](docs/architecture/README.md) |
| AWS deployment + screenshots | [docs/aws/AWS-DEPLOYMENT.md](docs/aws/AWS-DEPLOYMENT.md) |
| Design decisions and trade-offs | [docs/DESIGN-DECISIONS.md](docs/DESIGN-DECISIONS.md) |

## Tech stack

| Layer | Choice |
|---|---|
| Backend | Java 17, Spring Boot 3, Spring Security (JWT), Spring Data JPA, Flyway, springdoc-openapi, AWS SDK v2 |
| Event processing | Amazon EventBridge custom bus, AWS Lambda (Python 3.12), Amazon SQS with DLQs |
| Data | PostgreSQL 16 (Amazon RDS), one schema per service · DynamoDB for analytics aggregates |
| Frontend | SvelteKit 2 + Svelte 5 runes (static SPA), Lit 3 web components (TypeScript) |
| Local | Docker Compose, LocalStack, nginx gateway, Swagger UI |
| Cloud | S3 + CloudFront, ALB, ECS Fargate (Spot) + Auto Scaling, ECR, Cloud Map, Secrets Manager, IAM, CloudWatch, SNS |

## System architecture

```mermaid
flowchart LR
  B[Browser<br/>SvelteKit SPA + Lit] -->|HTTPS| CF[CloudFront]
  CF -->|/*| S3[(S3 private bucket<br/>static SPA)]
  CF -->|/api/*<br/>X-Origin-Verify| ALB[Application Load Balancer<br/>public subnets]

  subgraph APP[Private app subnets - ECS Fargate]
    US[user-service :8081]
    AS[activity-service :8082]
    CS[challenge-service :8083]
    IS[integration-service :8084]
    AN[analytics-service :8085]
    RS[recommendation-service :8086]
  end

  ALB --> US & AS & CS & IS & AN & RS

  subgraph DATA[Private data subnets]
    RDS[(RDS PostgreSQL<br/>schema per service)]
  end
  DDB[(DynamoDB<br/>habitloop-analytics)]

  US & AS & CS & IS & RS --> RDS
  AN --> DDB

  IS -- PartnerEventReceived --> EB{{EventBridge<br/>habitloop-bus}}
  AS -- ActivityLogged / Created / ScheduleChanged --> EB
  CS -- Challenge* --> EB
  RS -- RecommendationAccepted --> EB
  EB --> L[Lambda<br/>event-normalizer]
  L -- PartnerEventNormalized / Rejected --> EB
  EB --> Q1[[activity-ingest-queue]] --> AS
  EB --> Q2[[integration-status-queue]] --> IS
  EB --> Q3[[analytics-queue]] --> AN
  EB --> Q4[[challenge-feed-queue]] --> CS

  RS -. REST: insights .-> AN
  RS -. REST: apply schedule .-> AS
  AS -. REST: challenge membership .-> CS
  IS -. REST: activity ownership .-> AS
```

### Microservices and data ownership

| Service | Responsibility | Owns (store) | Talks to |
|---|---|---|---|
| **User** | Register/login, issues JWTs (`sub`, `tenantId`, `role`), tenant and profile data | `users` schema: tenants, users | none (other services only validate its JWT) |
| **Activity** | Habits, schedule rules (days + preferred time + timezone), DONE/MISSED/PARTIAL logs | `activity` schema: activities, logs, processed_events | publishes `Activity*` events; consumes `activity-ingest-queue` (partner events); calls Challenge to check membership |
| **Challenge** | Public/private challenges, invites, join/leave, community feed | `challenge` schema | publishes `Challenge*`; consumes `challenge-feed-queue` (check-ins) |
| **Integration** | Partner connections, metric→habit mappings, signed webhooks, raw partner events | `integration` schema: connections, partner_events, outbox | publishes `PartnerEventReceived` (via outbox); consumes `integration-status-queue` |
| **Analytics** | Completion rates, trends, streaks, cohorts, challenge progress | DynamoDB `habitloop-analytics` (`PK=TENANT#t#USER#u`) | consumes `analytics-queue` |
| **Recommendation** | Analyses timing and completion, suggests TIME_SHIFT or FREQUENCY_ADJUST, accept/dismiss | `recommendation` schema | REST to Analytics (insights) and Activity (apply schedule); publishes `RecommendationAccepted` |
| **Lambda event-normalizer** | Validates, enriches and normalises partner events (unit/metric mapping, plausibility, age, clock skew) | none (stateless) | EventBridge in → EventBridge out |

Every service shares the `services/common` library: JWT validation, a `TenantContext` filled per request, an RFC 7807 error model,
correlation ids in the logs, the event envelope (`eventId`, `eventType`, `tenantId`, `occurredAt`, `data`) and the SQS consumer.

### End-to-end flow (case study steps 1–8)

```mermaid
sequenceDiagram
  autonumber
  participant U as User (SPA)
  participant US as user-service
  participant AS as activity-service
  participant CS as challenge-service
  participant IS as integration-service
  participant EB as EventBridge
  participant L as Lambda normalizer
  participant AN as analytics-service
  participant RS as recommendation-service
  U->>US: POST /api/auth/register → JWT
  U->>AS: POST /api/activities (habit + schedule)
  U->>CS: POST /api/challenges/{id}/join
  U->>IS: POST /api/integrations/connections (wearable)
  Note over IS: device / partner sends signed webhook
  IS->>IS: verify HMAC, idempotency key, store raw event in RDS + outbox
  IS->>EB: PartnerEventReceived
  EB->>L: rule partner-event-received
  L->>EB: PartnerEventNormalized (or Rejected + reason)
  EB->>AS: SQS activity-ingest-queue
  AS->>AS: create activity log (dedupe on eventId)
  AS->>EB: ActivityLogged
  EB->>AN: SQS analytics-queue → update DynamoDB aggregates
  EB->>CS: SQS challenge-feed-queue → challenge check-in
  EB->>IS: SQS integration-status-queue → event marked PROCESSED
  U->>RS: POST /api/recommendations/generate
  RS->>AN: GET insights (hour and weekday success rates)
  RS-->>U: "Move run from 07:00 to 18:00 (82% vs 31%)"
  U->>RS: POST /{id}/accept
  RS->>AS: PUT /api/activities/{id}/schedule
  Note over US,RS: logs + metrics → CloudWatch (dashboard, alarms → SNS email)
```

### Synchronous vs asynchronous

- **Synchronous REST** where the user needs the answer immediately: login, CRUD, accepting a recommendation (the schedule must change now).
  Internal calls go through Cloud Map DNS (`*.habitloop.local`) on AWS, or Docker DNS locally, and forward the user's JWT.
- **Asynchronous events** where work can happen later or fan out: partner ingestion, analytics aggregation, challenge feed.
  The producer publishes once to EventBridge; rules route each event to the consumers that care, through SQS queues.
  SQS buffers spikes, retries failures and moves poison messages to a DLQ.

### Reliability: idempotency and retries

| Hop | Mechanism |
|---|---|
| Partner → Integration | HMAC-SHA256 signature, `Idempotency-Key` header, unique `(connection, partnerEventId)` → duplicates return 202 without creating a new event |
| Integration → EventBridge | transactional **outbox** table; a scheduler publishes and retries, so a crash never loses an event |
| EventBridge → Lambda | 2 async retries, then the on-failure destination `normalizer-dlq` |
| EventBridge → SQS | rule retry policy (10 attempts / 1 h); each queue has a DLQ after 5 receives |
| SQS → services | `processed_events` / conditional DynamoDB writes keyed by `eventId` make consumers idempotent |
| Lambda output | deterministic ids (`norm-<partnerEventId>`) so a re-run creates the same downstream event |

### Multi-tenancy

- The JWT carries `tenantId`. `JwtAuthenticationFilter` puts it into `TenantContext`, and every repository query is scoped by `tenant_id`.
- Shared database, schema per service, row-level tenant isolation, with an index on `tenant_id` in every table.
- In DynamoDB the partition key is prefixed with `TENANT#<id>`, so one tenant's items can never be read with another tenant's key.
- Every event envelope carries `tenantId`, and consumers re-check it before writing.

### Recommendation engine

The engine is deterministic and explainable. For each activity, over the last 28 days:
- **TIME_SHIFT**: logs are bucketed by hour of day. If at least 40% of successful completions fall in a window other than the scheduled time,
  that window is suggested, with the success rate as evidence.
- **FREQUENCY_ADJUST**: if completion is below 50%, it suggests keeping only the strongest weekdays (dropping days under 30%).
  If completion is above 90%, it suggests adding a day.
- It needs at least 5 scheduled days of data. Confidence grows with data volume. Dismissed suggestions get a cooldown.
- **Accept** calls activity-service `PUT /schedule`, so the dashboard and future analytics use the new schedule.

## Frontend

- `frontend/components`: Lit 3 web components:
  - `hl-activity-summary`
  - `hl-challenge-card`
  - `hl-partner-tile`
  - `hl-chart-widget` (SVG charts)
  - `hl-recommendation-card`

  They follow "properties in, CustomEvents out", use Shadow DOM and are themed through CSS custom properties.
- `frontend/app`: SvelteKit 2 with `adapter-static`, using Svelte 5 runes (`$state`, `$derived`, `$effect`) in `*.svelte.ts` stores (auth, dashboard, toasts).
  - Routes: `/onboarding`, `/login`, `/dashboard`, `/activities`, `/challenges`, `/integrations`, `/analytics`, `/recommendations`, `/profile`.
  - Form actions (create activity, accept invite, link integration) are progressive-enhancement Svelte actions on `<form>`. They handle validation and pending/error state on the client, because a static S3 site has no server for SvelteKit server actions.
  - The dashboard updates optimistically after a log, then polls analytics until the asynchronous pipeline catches up. Device test events show up the same way.

## Repository layout

```
services/      common + 6 Spring Boot services (Maven multi-module)
lambdas/       event-normalizer (Python 3.12) + unit tests
frontend/      components (Lit) + app (SvelteKit)
infra/local/   nginx gateway (mimics ALB path routing), LocalStack init
infra/aws/     numbered AWS CLI scripts 01–10 + teardown
docs/          setup, API, walkthrough, architecture, AWS deployment
scripts/       build and demo data
```

## Quick start

```bash
./scripts/build.sh                 # builds the Lambda zip and the Java services
docker compose up -d --build       # Postgres, LocalStack, 6 services, gateway, Swagger, frontend
./scripts/seed-demo.sh             # demo@habitloop.dev / Passw0rd! with 4 weeks of history
open http://localhost:3000
```

See [docs/SETUP.md](docs/SETUP.md) for details and troubleshooting.

# User walkthrough

This scenario follows the case study's end-to-end flow. Every step lists what the user does in the UI, the API call behind it
and what happens inside the system. It works the same way locally (http://localhost:3000) and on AWS
(https://d2ubroswqm3tp6.cloudfront.net).

> Shortcut: `./scripts/seed-demo.sh` creates **demo@habitloop.dev / Passw0rd!** with 4 weeks of history, so steps 4–7 show data immediately.
> `./scripts/smoke-test.sh` runs this whole scenario through the API.

---

## 1. Register and onboard — `/login` → `/onboarding`

**UI:** Choose *Create account* and enter a name, email, password, timezone and a **workspace (tenant) name**, for example "Loop Runners".
Onboarding then asks for your first habit.

```http
POST /api/auth/register
{ "email": "maya@habitloop.dev", "password": "Passw0rd!", "displayName": "Maya",
  "timezone": "Asia/Kolkata", "tenantName": "Loop Runners" }
→ 201 { "token": "<JWT>", "user": { ... } }
```

**Inside:** user-service creates the tenant and the user (BCrypt password) and signs a JWT with `sub`, `tenantId` and `role` claims.
Every other service validates the same JWT and scopes every query by `tenantId`. This is the multi-tenancy boundary.

## 2. Create a habit — `/activities` (form action)

**UI:** *New activity*: "Morning run", category FITNESS, weekly on Mon/Wed/Fri, preferred time 07:00, 30 min, target 5000 steps.

```http
POST /api/activities
{ "name": "Morning run", "category": "FITNESS", "frequency": "WEEKLY",
  "daysOfWeek": ["MONDAY","WEDNESDAY","FRIDAY"], "preferredTime": "07:00",
  "durationMinutes": 30, "targetValue": 5000, "targetUnit": "steps", "timezone": "Asia/Kolkata" }
```

**Inside:** activity-service stores the habit and its schedule rules in its own schema and publishes `ActivityCreated` to EventBridge.

## 3. Mark it done, partial or missed — `/dashboard`

**UI:** The *Today* list shows each scheduled habit as an `<hl-activity-summary>` card with **Done / Partial / Missed** buttons. Click **Done**.
The streak and completion chart refresh immediately, with no page reload.

```http
POST /api/activities/{id}/logs   { "date": "2026-11-28", "time": "19:15", "status": "DONE" }
```

**Inside:** activity-service saves the log and publishes `ActivityLogged`.
EventBridge rule `activity-to-analytics` → `analytics-queue` (SQS) → analytics-service updates the per-user and per-challenge
aggregates in DynamoDB. The dashboard's rune-based store (`dashboard.svelte.ts`) refreshes after the action and polls briefly,
so asynchronous updates also appear.

## 4. View analytics — `/analytics`

**UI:** Summary tiles (completion rate, streaks), daily completion and done/partial/missed charts (`<hl-chart-widget>` Lit component),
habits ranked by consistency and a tenant-wide cohort chart.

```http
GET /api/analytics/summary
GET /api/analytics/trends?days=30
GET /api/analytics/activities/{id}
GET /api/analytics/cohorts
```

**Inside:** these are read-only queries on the DynamoDB aggregates (`PK = TENANT#t#USER#u`). The writes already happened asynchronously in step 3,
so reads stay fast and the service never queries another service's database.

## 5. Join a challenge and invite a friend — `/challenges`

**UI:** Create a challenge such as "November Move", PUBLIC, 3 check-ins a week. Its card (`<hl-challenge-card>`) shows progress.
Open it and **Invite** friend@habitloop.dev. The friend signs in, sees the invite and clicks **Accept**.
Logs for habits linked to the challenge appear in its **feed**.

```http
POST /api/challenges                                { "name": "November Move", "visibility": "PUBLIC", ... }
POST /api/challenges/{id}/invites                   { "email": "friend@habitloop.dev" }
POST /api/challenges/invites/{inviteId}/accept      (as the friend)
GET  /api/challenges/{id}/feed
GET  /api/analytics/challenges/{id}/progress
```

**Inside:** challenge-service publishes `ChallengeJoined` and `ChallengeInviteSent`. The `challenge-checkins` rule sends `ActivityLogged` events
for linked habits to `challenge-feed-queue`, which builds the feed. Private challenges are visible only to participants and invitees.

## 6. Connect a wearable — `/integrations`

**UI:** The *Fitbit (simulated)* tile (`<hl-partner-tile>`) → **Connect**, then map metric **STEPS → Morning run** with a target of 5000.
The *Partner webhooks* table shows the **webhook path and secret**, which is what a real partner would be configured with. Click **Send test event** (7,200 steps).
The event list shows `RECEIVED` → `NORMALIZED` → `APPLIED`, and the dashboard shows a new log with source **PARTNER**.

```http
POST /api/integrations/connections  { "provider": "FITBIT_SIM", "mappings": [{ "metric": "STEPS", "activityId": "...", "targetValue": 5000 }] }
POST /api/integrations/connections/{id}/test-event   { "metric": "STEPS", "value": 7200 }

# what a real partner would call:
POST /api/webhooks/FITBIT_SIM/{connectionId}
X-Partner-Signature: sha256=<HMAC of body with the connection secret>
Idempotency-Key: <unique per event>
→ 202 Accepted
```

**Inside (case study flow steps 3–5):**
1. integration-service checks the HMAC signature and idempotency key, then stores the raw event **in RDS** together with an outbox row in one transaction.
2. It publishes `PartnerEventReceived`. The rule invokes the **Lambda** `habitloop-event-normalizer`, which validates (mapped metric,
   plausible range, not stale, not in the future), enriches it with the activity, target and local date, and normalizes it to `DONE` or `PARTIAL`.
3. The Lambda emits `PartnerEventNormalized` or `PartnerEventRejected`. Normalized events go to `activity-ingest-queue` →
   activity-service creates a PARTNER log (deduplicated by event id) → `ActivityLogged` → analytics, as in step 3.
4. Status events go back to integration-service, which moves the event to `APPLIED` or `REJECTED`.
   Failures retry (Lambda twice, SQS up to 5 receives) and then land in a **DLQ**.

Try a rejected event: send `{ "metric": "STEPS", "value": 999999 }` and it ends up `REJECTED` with reason `IMPLAUSIBLE_VALUE`.

## 7. Recommendations — `/recommendations`

**UI:** Click **Refresh suggestions**. "Morning run" is planned for 07:00, but the seeded history shows it is actually done around 19:20,
so an `<hl-recommendation-card>` appears:

- **TIME_SHIFT**: *Move "Morning run" to 19:00*. "You completed N of M timed check-ins around 19:00, but it is planned for 07:00 …"
- **FREQUENCY_ADJUST** cards appear when completion is below 50% (drop the weakest days) or 90% or more (add a day).

Each card shows the rationale, the evidence (completion by weekday and time) and a confidence score. Click **Accept** on the time shift.

```http
POST /api/recommendations/generate
GET  /api/recommendations
POST /api/recommendations/{id}/accept        (or /dismiss: hidden for 7 days)
```

**Inside:** recommendation-service reads the last 28 days of aggregates from analytics-service, applies the rules
(at least 5 scheduled days of history; time shift when one hour holds at least 40% of at least 3 timed logs and differs from the planned hour;
reduce frequency when completion is below 50%, add a day when it is 90% or more) and stores the suggestion. **Accept** calls activity-service `PUT /api/activities/{id}/schedule` with the user's JWT,
so the habit's preferred time really becomes 19:00, and publishes `RecommendationAccepted`.

## 8. Back on the dashboard

The habit now shows **19:00**. Each new log, manual or from the wearable, updates the streak, completion and challenge progress,
which completes the loop: **track → analyze → recommend → adapt**.

## 9. Observe it (AWS)

In CloudWatch, the `habitloop-overview` dashboard shows ALB requests, 5xx errors and latency, ECS CPU and memory, Lambda invocations and errors,
SQS queue depth and DLQ messages, and auth failures. The log groups `/ecs/habitloop/*` and `/aws/lambda/habitloop-event-normalizer` show the trace of
the partner event from step 6. See [aws/AWS-DEPLOYMENT.md](aws/AWS-DEPLOYMENT.md).

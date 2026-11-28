# Local setup (Docker Compose)

The whole platform runs on one machine: Postgres, LocalStack (EventBridge, SQS, Lambda, DynamoDB), the 6 services,
an nginx gateway that mimics the ALB path routing, Swagger UI and the frontend.
The services use the real AWS SDK; locally they simply point at LocalStack (`AWS_ENDPOINT`).

## Prerequisites

| Tool | Version |
|---|---|
| Docker + Docker Compose v2 | 24+ (about 6 GB RAM free for the stack) |
| JDK | 17 |
| Maven | 3.9+ |
| zip, curl, jq | any (used by the scripts) |
| Node.js | 20+ (only for frontend development outside Docker) |

## 1. Build

```bash
git clone https://github.com/aryantyagi022/HabitLoop.git
cd HabitLoop
./scripts/build.sh
```

`build.sh` zips the Lambda (`lambdas/event-normalizer/dist/event-normalizer.zip`, mounted into LocalStack) and runs
`mvn package` for `common` and the 6 services. It also runs the unit and integration tests; add `-DskipTests` to skip them.

## 2. Start

```bash
docker compose up -d --build
docker compose ps        # wait until every service is "running" (Spring Boot takes about 30–60 s)
```

| URL | What |
|---|---|
| http://localhost:3000 | HabitLoop web app |
| http://localhost:8088/api/... | API gateway (same paths as CloudFront/ALB in AWS) |
| http://localhost:8088/docs/ | Swagger UI for all 6 services |
| localhost:5433 | Postgres (`habitloop` / `habitloop`) |
| localhost:4566 | LocalStack |

Host ports can be changed with `GATEWAY_PORT`, `FRONTEND_PORT`, `POSTGRES_PORT` and `LOCALSTACK_PORT`, for example `FRONTEND_PORT=3001 docker compose up -d`.

On startup, LocalStack runs `infra/local/localstack/init-aws.sh`. It creates the same event bus, rules, queues with DLQs, Lambda and DynamoDB table
as `infra/aws/05-events.sh` and `03-data.sh` do in AWS.

## 3. Verify

```bash
./scripts/smoke-test.sh      # register → activity → log → challenge → partner event → analytics → recommendation
./scripts/seed-demo.sh       # demo tenant with 4 weeks of history so recommendations appear
```

Sign in at http://localhost:3000 with **demo@habitloop.dev / Passw0rd!** (a second user, friend@habitloop.dev, has the same password).
Then follow [WALKTHROUGH.md](WALKTHROUGH.md).

The Postman collection runs end to end as well:

```bash
npx newman run docs/api/HabitLoop.postman_collection.json
```

## 4. Tests

```bash
mvn test                                         # JUnit 5 + Mockito, Spring MVC slice and integration tests
cd lambdas/event-normalizer && python3 -m unittest discover -s tests
cd frontend && npm install && npm test            # Lit components and app utils (Vitest)
```

## Frontend development (hot reload)

```bash
cd frontend
npm install
npm run dev        # Vite dev server on :5173, proxies /api to http://localhost:8088
```

## Useful commands

```bash
docker compose logs -f activity-service                    # follow one service
docker compose exec localstack awslocal sqs list-queues    # inspect the event layer
docker compose exec localstack awslocal logs tail /aws/lambda/habitloop-event-normalizer
docker compose down            # stop (keeps data)
docker compose down -v         # stop and wipe the database
```

## Troubleshooting

| Symptom | Fix |
|---|---|
| `event-normalizer.zip` mount error | Run `./scripts/build.sh` (or `lambdas/event-normalizer/build.sh`) before `docker compose up` |
| A service restarts in a loop | `docker compose logs <svc>`. It is usually Postgres or LocalStack still starting; it recovers by itself |
| Port already in use | Override the host port, e.g. `GATEWAY_PORT=8090 docker compose up -d` |
| Partner event stays `RECEIVED` | The outbox relay runs every 30 s; check `docker compose logs localstack` for Lambda errors |
| No recommendations | Needs at least 5 scheduled days of logs; run `./scripts/seed-demo.sh` |

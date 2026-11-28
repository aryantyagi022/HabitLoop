# AWS deployment

HabitLoop runs in **ap-south-1 (Mumbai)**. It was deployed with plain AWS CLI scripts in [`infra/aws/`](../../infra/aws), not Terraform. Each script is idempotent: it creates a resource only if it is missing and saves IDs to `infra/aws/.state.env`, which git ignores.

**Live:** https://d2ubroswqm3tp6.cloudfront.net · API docs: https://d2ubroswqm3tp6.cloudfront.net/docs/

Diagram: [../architecture/network-architecture.png](../architecture/network-architecture.png)

## Prerequisites

- An AWS account and an IAM Identity Center user. I used the SSO profile `habitloop` (`aws sso login --profile habitloop`).
- AWS CLI v2, Docker, Java 17, Node 20 and Python 3.
- An email address for alerts.

## Deploy order

```bash
cd infra/aws
./01-network.sh
./02-security.sh
./03-data.sh --wait
./04-ecr-push.sh
./05-events.sh
./06-iam.sh
./07-alb.sh
./08-ecs.sh
./09-frontend.sh
./10-observability.sh
```

| # | Script | Creates | Critical settings |
|---|--------|---------|-------------------|
| 01 | `01-network.sh` | VPC `habitloop-vpc` 10.0.0.0/16, 6 subnets in 2 AZs, IGW, NAT gateway, route tables `habitloop-{public,app,data}-rt`, S3 + DynamoDB gateway endpoints | Only the public route table points to the IGW. The app route table sends `0.0.0.0/0` to the NAT. The data route table is local only. |
| 02 | `02-security.sh` | `habitloop-alb-sg`, `habitloop-app-sg`, `habitloop-db-sg`, `habitloop-data-nacl` | The ALB accepts traffic only from the CloudFront origin-facing prefix list. Tasks accept only the ALB and each other. The DB accepts only the tasks. The NACL is a second, stateless layer. |
| 03 | `03-data.sh` | Secrets `habitloop/db`, `habitloop/jwt`, `habitloop/origin-verify`; RDS `habitloop-db`; DynamoDB `habitloop-analytics` | Secrets are generated randomly and never written to disk. RDS is PostgreSQL 16, db.t4g.micro, gp3, encrypted, **not publicly accessible**, in the data subnets. DynamoDB is on-demand with SSE and TTL. |
| 04 | `04-ecr-push.sh` | 6 private ECR repos `habitloop/<service>`, images tagged with the git SHA | Scan on push; lifecycle policy keeps the last 3 images. |
| 05 | `05-events.sh` | Bus `habitloop-bus`; SQS queues each with a DLQ; Lambda `habitloop-event-normalizer`; 6 rules | Queue policies allow `sqs:SendMessage` only from this bus's rules. maxReceiveCount is 5, and rule retries are 10 attempts within 1 hour. The Lambda retries twice, then goes to its on-failure destination `normalizer-dlq`. |
| 06 | `06-iam.sh` | `habitloop-ecs-execution-role` + one task role per service | The execution role can read only the db and jwt secrets. The task roles are least privilege: see the table below. |
| 07 | `07-alb.sh` | ALB `habitloop-alb`, 6 target groups `hl-*`, listener :80 | Default action is 403. Each rule requires a path pattern **and** the `X-Origin-Verify` header. Health check is `/actuator/health`. Invalid headers are dropped. |
| 08 | `08-ecs.sh` | Cluster `habitloop`, Cloud Map `habitloop.local`, 6 task definitions and services, autoscaling | Fargate Spot, 0.5 vCPU / 1 GB, `assignPublicIp=DISABLED` in the app subnets. Secrets are injected through `secrets` and config through `environment`. Circuit breaker with rollback. Autoscaling 1–2 tasks at 70% CPU. |
| 09 | `09-frontend.sh` | Private bucket `habitloop-web-<account>`, OAC, CloudFront function `habitloop-spa-rewrite`, distribution | Block Public Access on. Bucket policy allows only this distribution. `/*` goes to S3 (redirect-to-https, CachingOptimized, security headers). `/api/*` goes to the ALB (https-only, CachingDisabled, AllViewerExceptHost, adds the origin header). TLS 1.2+, HTTP/2 and HTTP/3. |
| 10 | `10-observability.sh` | SNS `habitloop-alerts`, metric filters, 10 alarms, dashboard `habitloop-overview`, rule `habitloop-ecs-task-stopped` | Alarms send to SNS, then email. Task stopped/restarted events also go to SNS. |

### IAM roles

| Role | Allowed |
|------|---------|
| `habitloop-user-task-role` | nothing (only needs RDS, which uses network + DB credentials) |
| `habitloop-activity-task-role` | `events:PutEvents` on the bus, consume `activity-ingest-queue` |
| `habitloop-challenge-task-role` | `events:PutEvents`, consume `challenge-feed-queue` |
| `habitloop-integration-task-role` | `events:PutEvents`, consume `integration-status-queue` |
| `habitloop-analytics-task-role` | consume `analytics-queue`, read/write `habitloop-analytics` table |
| `habitloop-recommendation-task-role` | `events:PutEvents` |
| `habitloop-normalizer-role` (Lambda) | CloudWatch Logs, `events:PutEvents` on the bus, send to `normalizer-dlq` |

### Configuration vs secrets

| Kind | Where | Examples |
|------|-------|----------|
| Secrets | Secrets Manager, injected by ECS into the container at start | `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` |
| Configuration | Task definition `environment` (the ECS equivalent of a ConfigMap) | `DB_URL`, `EVENT_BUS_NAME`, queue URLs, `*_SERVICE_URL=http://<svc>.habitloop.local:<port>` |
| Images | ECR | Contain no secrets and no environment-specific config; the same image runs in Docker Compose and on ECS |

### CloudWatch alarms

| Alarm | Fires when |
|-------|------------|
| `habitloop-alb-5xx` | ≥ 5 target + ELB 5xx in 5 min (API failures) |
| `habitloop-alb-latency-p95` | p95 target response time > 2 s |
| `habitloop-alb-unhealthy-targets` | any unhealthy target for 2 periods (crash or restart loop) |
| `habitloop-auth-failures` | ≥ 20 `AUTH_FAILURE` log lines in 5 min |
| `habitloop-service-errors` | ≥ 10 ERROR log lines in 5 min |
| `habitloop-ecs-cpu-high` | max service CPU > 85% |
| `habitloop-dlq-messages` | any message in a DLQ |
| `habitloop-queue-age` | oldest queue message > 5 min (consumer stuck) |
| `habitloop-lambda-errors` | normalizer Lambda errors ≥ 1 |
| `habitloop-rds-cpu-high` | RDS CPU > 80% |

Logs: `/ecs/habitloop/<service>` and `/aws/lambda/habitloop-event-normalizer`, each with 3-day retention.

## Verify the deployment

```bash
CF=https://d2ubroswqm3tp6.cloudfront.net
curl -s -o /dev/null -w '%{http_code}\n' $CF/                       # 200 (SPA from S3)
curl -s $CF/api/auth/login -H 'content-type: application/json' \
  -d '{"email":"nobody@example.com","password":"wrong"}'            # 401 JSON from user-service
ALB=$(grep ALB_DNS infra/aws/.state.env | cut -d= -f2)
curl -s -m 5 http://$ALB/api/activities || echo "blocked"           # direct ALB access is blocked (SG / 403)
```

## Screenshots

All screenshots are from the AWS console in ap-south-1.

### Network

**VPC resource map:** `habitloop-vpc` with 6 subnets across two AZs, the public/app/data route tables, the internet gateway, the NAT gateway and the S3 and DynamoDB gateway endpoints.

![VPC resource map](screenshots/01-vpc-resource-map.png)

**Subnets:** two public, two app and two data subnets, one of each in ap-south-1a and ap-south-1b.

![Subnets](screenshots/02-subnets.png)

**App route table:** `0.0.0.0/0` goes to the NAT gateway, and S3/DynamoDB traffic goes through the gateway endpoints.

![App route table](screenshots/03-route-tables.png)

**Database security group:** port 5432 is open only to `habitloop-app-sg`.

![DB security group](screenshots/04-security-groups.png)

**ALB security group:** port 80 is open only to the CloudFront origin-facing prefix list, so nobody can reach the ALB directly from the internet.

![ALB security group](screenshots/05-alb-sg-prefix-list.png)

**Data subnet NACL:** a stateless second layer that allows 5432 in from the app subnets and return traffic out, and denies the rest.

![Data NACL](screenshots/06-nacl.png)

### Load balancer and containers

**ALB listener rules:** each rule needs both the path pattern and the `X-Origin-Verify` header. The default action is 403.

![ALB listener rules](screenshots/07-alb-listener-rules.png)

**Target group:** `hl-activity` with healthy IP targets (the Fargate tasks).

![Target group](screenshots/08-target-groups.png)

**ECS services:** all 6 services running on Fargate Spot in the `habitloop` cluster.

![ECS services](screenshots/09-ecs-services.png)

**Task definition:** configuration comes from `environment`, secrets come from Secrets Manager through `valueFrom`, and each service has its own task role and awslogs setup.

![Task definition](screenshots/10-ecs-task-definition.png)

**Service auto scaling:** 1 to 2 tasks, scaling on 70% average CPU.

![ECS autoscaling](screenshots/11-ecs-autoscaling.png)

**ECR:** 6 private repositories with scan on push enabled.

![ECR repositories](screenshots/12-ecr-repos.png)

### Data

**RDS:** PostgreSQL 16 in the data subnets, not publicly accessible, storage encrypted.

![RDS](screenshots/13-rds.png)

**DynamoDB:** `habitloop-analytics` items for streaks and daily trends, keyed by `TENANT#...#USER#...`.

![DynamoDB](screenshots/14-dynamodb.png)

**Secrets Manager:** the three `habitloop/*` secrets (db, jwt, origin-verify).

![Secrets](screenshots/15-secrets.png)

### Events

**EventBridge rules:** the 6 rules on `habitloop-bus` and their targets.

![EventBridge rules](screenshots/16-eventbridge-rules.png)

**Lambda:** `habitloop-event-normalizer` with its EventBridge trigger and the on-failure destination `normalizer-dlq`.

![Lambda](screenshots/17-lambda.png)

**SQS:** the four consumer queues, each with its own DLQ.

![SQS queues](screenshots/18-sqs.png)

### Security

**IAM task role:** `habitloop-analytics-task-role` can only consume `analytics-queue` and read/write the `habitloop-analytics` table.

![IAM task role](screenshots/19-iam-task-role.png)

**S3 bucket:** Block Public Access is on, and the bucket policy only allows this CloudFront distribution.

![S3 bucket permissions](screenshots/20-s3-bucket.png)

### CloudFront

**Behaviors:** `/api/*` goes to the ALB with caching disabled, and everything else goes to S3.

![CloudFront behaviors](screenshots/21-cloudfront-behaviors.png)

**ALB origin:** CloudFront adds the `X-Origin-Verify` custom header to every API request (value hidden).

![CloudFront origins](screenshots/22-cloudfront-origins.png)

### Monitoring

**Dashboard:** `habitloop-overview` with ALB, ECS, SQS, Lambda, RDS and DynamoDB widgets.

![CloudWatch dashboard](screenshots/23-cloudwatch-dashboard.png)

**Alarms:** the 10 alarms, all sending to the `habitloop-alerts` SNS topic.

![CloudWatch alarms](screenshots/24-cloudwatch-alarms.png)

**Logs:** request logs from `activity-service` with request id and tenant.

![CloudWatch logs](screenshots/25-cloudwatch-logs.png)

### Running application

**Dashboard:** logged in through the CloudFront URL.

![App dashboard](screenshots/26-app-dashboard.png)

**Recommendations:** a timing suggestion that has been accepted.

![App recommendations](screenshots/27-app-recommendations.png)

## Cost

Approximate running cost in ap-south-1 is **about $4–5/day**. The main items are the NAT gateway, the ALB, RDS db.t4g.micro and 6 Fargate Spot tasks. CloudFront, Lambda, EventBridge, SQS, DynamoDB on-demand and the alarms stay within or near the free tier at demo traffic.

Choices that keep costs down:
- Fargate Spot.
- A single NAT gateway.
- Gateway endpoints instead of interface endpoints.
- Single-AZ RDS.
- Container Insights off.
- 3-day log retention.
- An ECR lifecycle policy.

## Teardown

```bash
CONFIRM=yes ./infra/aws/teardown.sh
```

This deletes the resources in reverse order: CloudFront, ECS, ALB, Lambda/EventBridge/SQS, RDS, DynamoDB, secrets, ECR, IAM, NAT/EIP and the VPC. Every resource is tagged `Project=habitloop`, so the Tag Editor shows if anything is left.

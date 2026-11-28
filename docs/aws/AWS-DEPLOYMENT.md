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

**Route tables:** one each for the public, app and data tiers, plus the VPC's main table.

![Route tables](screenshots/03-route-tables.png)

**App route table:** `0.0.0.0/0` goes to the NAT gateway, and S3/DynamoDB traffic goes through the gateway endpoints.

![App route table](screenshots/04-app-route-table.png)

**ALB security group:** port 80 is open only to the CloudFront origin-facing prefix list, so nobody can reach the ALB directly from the internet.

![ALB security group](screenshots/05-alb-sg.png)

**App security group:** ports 8081-8086 are open only to the ALB and to the services themselves.

![App security group](screenshots/06-app-sg.png)

**Database security group:** port 5432 is open only to `habitloop-app-sg`.

![DB security group](screenshots/07-db-sg.png)

**Data subnet NACL (inbound):** a stateless second layer that allows 5432 in from the two app subnets and denies everything else.

![Data NACL inbound](screenshots/08-data-nacl-inbound.png)

**Data subnet NACL (outbound):** only return traffic on ephemeral ports back to the app subnets.

![Data NACL outbound](screenshots/09-data-nacl-outbound.png)

### Load balancer and containers

**ALB listener rules:** each rule needs both the path pattern and the `X-Origin-Verify` header. The default action is 403.

![ALB listener rules](screenshots/10-alb-listener-rules.png)

**Target groups:** one per service, using IP targets because the tasks run on Fargate.

![Target groups](screenshots/11-target-groups.png)

**Target group:** `hl-activity` with a healthy target (the Fargate task).

![Target group](screenshots/12-target-group-activity.png)

**ECS services:** all 6 services running in the `habitloop` cluster.

![ECS services](screenshots/13-ecs-services.png)

**Task definitions:** one family per service.

![Task definitions](screenshots/14-task-definitions.png)

**Task definition:** `activity-service` with its own task role, the shared execution role and the image from ECR.

![Task definition](screenshots/15-task-definition.png)

**Task definition JSON:** plain config comes from `environment`, and secrets come from Secrets Manager through `valueFrom`. Only the ARN is in the task definition, never the value.

![Task definition secrets](screenshots/16-task-definition-secrets.png)

**Task size:** 0.5 vCPU and 1 GB memory on Fargate.

![Task definition resources](screenshots/17-task-definition-resources.png)

**Container environment and secrets:** the same split as seen in the console view.

![Container env and secrets](screenshots/18-container-env-secrets.png)

**Container logging:** awslogs driver sending to `/ecs/habitloop/activity-service`.

![Container logging](screenshots/19-container-logging.png)

**Service auto scaling:** 1 to 2 tasks, scaling on 70% average CPU.

![ECS autoscaling](screenshots/20-ecs-autoscaling.png)

**ECR:** 6 private repositories, encrypted with AES-256.

![ECR repositories](screenshots/21-ecr-repos.png)

### Data

**RDS connectivity:** in the data subnets, not publicly accessible, behind `habitloop-db-sg`.

![RDS connectivity](screenshots/22-rds-connectivity.png)

**RDS configuration:** PostgreSQL 16 on db.t4g.micro with storage encryption on.

![RDS configuration](screenshots/23-rds-configuration.png)

**DynamoDB items:** streaks, daily trends and processed event ids, keyed by `TENANT#...#USER#...` and `EVENT#...`.

![DynamoDB items](screenshots/24-dynamodb-items.png)

**DynamoDB table:** `habitloop-analytics` with a PK/SK key and on-demand capacity.

![DynamoDB table](screenshots/25-dynamodb-table.png)

**Secrets Manager:** the three `habitloop/*` secrets (db, jwt, origin-verify).

![Secrets](screenshots/26-secrets.png)

### Access

**IAM roles:** every service has its own `habitloop-*-task-role`, plus a shared execution role for ECS and `habitloop-normalizer-role` for the Lambda.

![IAM roles](screenshots/27-iam-roles.png)

**Analytics task role:** a single inline `least-privilege` policy. It can only read from `analytics-queue` and read/write the `habitloop-analytics` DynamoDB table, nothing else.

![IAM analytics role](screenshots/28-iam-analytics-role.png)

### Events

**EventBridge rules:** the rules on the custom `habitloop-bus`.

![EventBridge rules](screenshots/29-eventbridge-rules.png)

**Lambda:** `habitloop-event-normalizer`, triggered by the `partner-event-received` rule, with SQS as its on-failure destination.

![Lambda](screenshots/30-lambda.png)

**SQS:** the four consumer queues, each with its own DLQ, plus `normalizer-dlq` for the Lambda. All are encrypted with SSE-SQS.

![SQS queues](screenshots/31-sqs.png)

### Frontend and CloudFront

**S3 bucket:** Block Public Access is on, and the bucket policy only allows this CloudFront distribution.

![S3 bucket policy](screenshots/32-s3-bucket-policy.png)

**Behaviors:** `/api/*` goes to the ALB with caching disabled and HTTPS only, and everything else goes to S3 with HTTP redirected to HTTPS.

![CloudFront behaviors](screenshots/33-cloudfront-behaviors.png)

**Origins:** the S3 bucket (through Origin Access Control) and the ALB.

![CloudFront origins](screenshots/34-cloudfront-origins.png)

**ALB origin header:** CloudFront adds `X-Origin-Verify` to every API request. I blurred the value.

![CloudFront origin header](screenshots/35-cloudfront-origin-header.png)

### Monitoring

**Dashboard:** `habitloop-overview` with ALB requests and latency, auth failures, and ECS CPU/memory per service.

![CloudWatch dashboard](screenshots/36-cloudwatch-dashboard.png)

**Alarms:** my `habitloop-*` alarms (auth failures, service errors, 5xx, latency, unhealthy targets, DLQ, queue age, Lambda errors, CPU), plus the ones auto scaling creates.

![CloudWatch alarms](screenshots/37-cloudwatch-alarms.png)

**Log groups:** one per ECS service plus the Lambda, with 3-day retention.

![CloudWatch log groups](screenshots/38-cloudwatch-log-groups.png)

**Logs:** `activity-service` logs with request id and tenant, including the events it publishes and the partner events it applies.

![CloudWatch logs](screenshots/39-cloudwatch-logs.png)

### Running application

**Dashboard:** logged in through the CloudFront URL.

![App dashboard](screenshots/40-app-dashboard.png)

**Recommendations:** a new timing suggestion, with earlier accepted ones in the history.

![App recommendations](screenshots/41-app-recommendations.png)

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

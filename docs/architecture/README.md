# Network architecture

![HabitLoop AWS network architecture](network-architecture.png)

Source file: [network-architecture.drawio](network-architecture.drawio). Open it at https://app.diagrams.net, or in VS Code / IntelliJ with the draw.io plugin, to edit it. It uses the official AWS 2024 icon set.

## Tiers

| Tier | Subnets (ap-south-1a / 1b) | Route table | What lives here |
|------|----------------------------|-------------|-----------------|
| Edge (outside the VPC) | – | – | CloudFront, the S3 bucket for the SPA (private, OAC only) |
| Public | `habitloop-public-a` 10.0.0.0/24, `habitloop-public-b` 10.0.1.0/24 | `0.0.0.0/0 → IGW` | ALB, NAT gateway |
| Application (private) | `habitloop-app-a` 10.0.10.0/24, `habitloop-app-b` 10.0.11.0/24 | `0.0.0.0/0 → NAT`, S3/DynamoDB gateway endpoints | 6 ECS Fargate services |
| Data (private, isolated) | `habitloop-data-a` 10.0.20.0/24, `habitloop-data-b` 10.0.21.0/24 | local only, no internet route | RDS PostgreSQL |

Regional managed services such as EventBridge, Lambda, SQS, DynamoDB, Secrets Manager, ECR and CloudWatch sit outside the VPC. They are reached over HTTPS and authorised by IAM. Their traffic leaves through the NAT gateway, except S3 and DynamoDB, which go through the free gateway endpoints.

## Traffic flows

**1. User request (synchronous)**

```
Browser --HTTPS--> CloudFront
   /*      --> S3 (Origin Access Control, SigV4-signed)         static SvelteKit build
   /api/*  --> ALB :80 + header X-Origin-Verify: <secret>
                 listener rule: path-pattern AND header match   otherwise 403
                 --> target group hl-<service> (IP targets)
                 --> ECS task :808x in an app subnet
                 --> RDS :5432 in a data subnet (schema per service)
```

**2. Partner / wearable event (asynchronous)**

```
Partner webhook --> /api/webhooks/... --> integration-service
   stores raw event in RDS (idempotency key) --> PutEvents PartnerEventReceived
EventBridge rule partner-event-received --> Lambda habitloop-event-normalizer
   validate, enrich, normalise --> PutEvents PartnerEventNormalized | PartnerEventRejected
rules --> SQS activity-ingest-queue    --> activity-service writes activity log
      --> SQS integration-status-queue --> integration-service marks event processed/rejected
activity-service PutEvents ActivityLogged
      --> SQS analytics-queue      --> analytics-service updates streaks/trends in DynamoDB
      --> SQS challenge-feed-queue --> challenge-service updates challenge progress
```

Each queue has its own `-dlq` (maxReceiveCount 5). The Lambda has an on-failure destination, `normalizer-dlq`.

**3. Egress from private tasks**

The app subnets have no public IPs. ECR image pulls, Secrets Manager, EventBridge, SQS and CloudWatch Logs go out through the single NAT gateway in `public-a`. S3 (ECR layers) and DynamoDB use gateway endpoints, which avoids NAT data charges.

## Security controls

| Control | Rule |
|---------|------|
| `habitloop-alb-sg` | Inbound TCP 80 only from the managed prefix list `com.amazonaws.global.cloudfront.origin-facing` |
| ALB listener | Default action is a fixed 403. Requests are forwarded only when the path matches **and** `X-Origin-Verify` equals the secret in `habitloop/origin-verify`. Invalid header fields are dropped. |
| `habitloop-app-sg` | Inbound 8081–8086 from `alb-sg` and from itself (service-to-service calls through Cloud Map `*.habitloop.local`) |
| `habitloop-db-sg` | Inbound 5432 from `app-sg` only, all egress revoked |
| `habitloop-data-nacl` | Stateless second layer on the data subnets: inbound 5432 from the two app CIDRs, outbound 1024–65535 back to them, everything else denied |
| S3 | Block Public Access on; bucket policy allows `s3:GetObject` only for this CloudFront distribution (`AWS:SourceArn`) |
| IAM | One task role per service with only the actions it needs (for example, analytics can read `analytics-queue` and write the DynamoDB table, nothing else). The execution role can read only the `db` and `jwt` secrets. |
| Encryption | HTTPS from viewer to CloudFront; RDS storage, DynamoDB and Secrets Manager encrypted with KMS |

## High availability notes

The ALB and the ECS services span both AZs, and the RDS subnet group covers both data subnets. To keep cost low for the demo, RDS is single-AZ and there is one NAT gateway. In production you would enable Multi-AZ RDS and add one NAT gateway per AZ. See [DESIGN-DECISIONS.md](../DESIGN-DECISIONS.md).

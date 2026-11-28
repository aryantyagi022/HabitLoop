#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"
TRUST='{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"ecs-tasks.amazonaws.com"},"Action":"sts:AssumeRole"}]}'
BUS_ARN="arn:aws:events:$AWS_REGION:$ACCOUNT:event-bus/$BUS"
SQS="arn:aws:sqs:$AWS_REGION:$ACCOUNT"
TABLE_ARN="arn:aws:dynamodb:$AWS_REGION:$ACCOUNT:table/$TABLE"

role() {
  if ! aws iam get-role --role-name "$1" >/dev/null 2>&1; then
    log "IAM role $1"
    aws iam create-role --role-name "$1" --assume-role-policy-document "$TRUST" --tags Key=Project,Value=$APP >/dev/null
  fi
}

EXEC=habitloop-ecs-execution-role
role $EXEC
aws iam attach-role-policy --role-name $EXEC --policy-arn arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy
aws iam put-role-policy --role-name $EXEC --policy-name read-app-secrets --policy-document "{
  \"Version\":\"2012-10-17\",\"Statement\":[{\"Effect\":\"Allow\",\"Action\":\"secretsmanager:GetSecretValue\",
  \"Resource\":[\"$SECRET_DB_ARN\",\"$SECRET_JWT_ARN\"]}]}"
save EXEC_ROLE_ARN "arn:aws:iam::$ACCOUNT:role/$EXEC"

PUT="{\"Effect\":\"Allow\",\"Action\":\"events:PutEvents\",\"Resource\":\"$BUS_ARN\"}"
consume() { echo "{\"Effect\":\"Allow\",\"Action\":[\"sqs:ReceiveMessage\",\"sqs:DeleteMessage\",\"sqs:ChangeMessageVisibility\",\"sqs:GetQueueAttributes\",\"sqs:GetQueueUrl\"],\"Resource\":\"$SQS:$1\"}"; }
DDB="{\"Effect\":\"Allow\",\"Action\":[\"dynamodb:GetItem\",\"dynamodb:PutItem\",\"dynamodb:UpdateItem\",\"dynamodb:DeleteItem\",\"dynamodb:Query\",\"dynamodb:BatchGetItem\",\"dynamodb:BatchWriteItem\",\"dynamodb:DescribeTable\"],\"Resource\":\"$TABLE_ARN\"}"

declare -A POLICY=(
  [user-service]=""
  [activity-service]="$PUT,$(consume activity-ingest-queue)"
  [challenge-service]="$PUT,$(consume challenge-feed-queue)"
  [integration-service]="$PUT,$(consume integration-status-queue)"
  [analytics-service]="$(consume analytics-queue),$DDB"
  [recommendation-service]="$PUT"
)

for s in "${SERVICES[@]}"; do
  r="habitloop-${s%-service}-task-role"
  role "$r"
  if [[ -n "${POLICY[$s]}" ]]; then
    aws iam put-role-policy --role-name "$r" --policy-name least-privilege \
      --policy-document "{\"Version\":\"2012-10-17\",\"Statement\":[${POLICY[$s]}]}"
  fi
done
log "IAM roles ready"

#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"
ARN_PREFIX="arn:aws:sqs:$AWS_REGION:$ACCOUNT"
BUS_ARN="arn:aws:events:$AWS_REGION:$ACCOUNT:event-bus/$BUS"
RULES_ARN="arn:aws:events:$AWS_REGION:$ACCOUNT:rule/$BUS/*"

if ! aws events describe-event-bus --name "$BUS" >/dev/null 2>&1; then
  log "event bus $BUS"
  aws events create-event-bus --name "$BUS" --tags Key=Project,Value=$APP >/dev/null
fi

queue_policy() {
  cat <<JSON
{"Version":"2012-10-17","Statement":[{"Sid":"AllowHabitLoopRules","Effect":"Allow","Principal":{"Service":"events.amazonaws.com"},"Action":"sqs:SendMessage","Resource":"$ARN_PREFIX:$1","Condition":{"ArnLike":{"aws:SourceArn":"$RULES_ARN"}}}]}
JSON
}

queue() {
  local name=$1
  aws sqs create-queue --queue-name "$name-dlq" --attributes MessageRetentionPeriod=1209600,SqsManagedSseEnabled=true \
    --tags Project=$APP >/dev/null
  python3 - "$name" "$ARN_PREFIX" "$(queue_policy "$name")" > /tmp/hl-q.json <<'PY'
import json, sys
name, prefix, policy = sys.argv[1:]
print(json.dumps({"VisibilityTimeout": "30", "SqsManagedSseEnabled": "true",
  "RedrivePolicy": json.dumps({"deadLetterTargetArn": f"{prefix}:{name}-dlq", "maxReceiveCount": "5"}),
  "Policy": policy}))
PY
  local url
  url=$(aws sqs create-queue --queue-name "$name" --tags Project=$APP --query QueueUrl --output text 2>/dev/null \
        || aws sqs get-queue-url --queue-name "$name" --query QueueUrl --output text)
  aws sqs set-queue-attributes --queue-url "$url" --attributes file:///tmp/hl-q.json
  log "queue $name (+dlq)"
  save "Q_$(echo "${name%-queue}" | tr 'a-z-' 'A-Z_')" "$url"
}

queue activity-ingest-queue
queue integration-status-queue
queue analytics-queue
queue challenge-feed-queue
aws sqs create-queue --queue-name normalizer-dlq --attributes MessageRetentionPeriod=1209600,SqsManagedSseEnabled=true --tags Project=$APP >/dev/null

ROLE=habitloop-normalizer-role
if ! aws iam get-role --role-name $ROLE >/dev/null 2>&1; then
  log "IAM role $ROLE"
  aws iam create-role --role-name $ROLE --tags Key=Project,Value=$APP --assume-role-policy-document \
    '{"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"Service":"lambda.amazonaws.com"},"Action":"sts:AssumeRole"}]}' >/dev/null
  aws iam attach-role-policy --role-name $ROLE --policy-arn arn:aws:iam::aws:policy/service-role/AWSLambdaBasicExecutionRole
  sleep 10
fi
aws iam put-role-policy --role-name $ROLE --policy-name normalizer-least-privilege --policy-document "{
  \"Version\":\"2012-10-17\",\"Statement\":[
   {\"Effect\":\"Allow\",\"Action\":\"events:PutEvents\",\"Resource\":\"$BUS_ARN\"},
   {\"Effect\":\"Allow\",\"Action\":\"sqs:SendMessage\",\"Resource\":\"$ARN_PREFIX:normalizer-dlq\"}]}"

"$ROOT/lambdas/event-normalizer/build.sh" >/dev/null
ZIP="$ROOT/lambdas/event-normalizer/dist/event-normalizer.zip"
aws logs create-log-group --log-group-name /aws/lambda/$LAMBDA 2>/dev/null || true
aws logs put-retention-policy --log-group-name /aws/lambda/$LAMBDA --retention-in-days 3
if ! aws lambda get-function --function-name $LAMBDA >/dev/null 2>&1; then
  log "Lambda $LAMBDA"
  for i in 1 2 3 4 5; do
    aws lambda create-function --function-name $LAMBDA --runtime python3.12 --architectures arm64 \
      --handler handler.lambda_handler --zip-file "fileb://$ZIP" --timeout 15 --memory-size 128 \
      --role "arn:aws:iam::$ACCOUNT:role/$ROLE" --environment "Variables={EVENT_BUS_NAME=$BUS}" \
      --tags Project=$APP >/dev/null && break
    sleep 8
  done
else
  log "update Lambda code"
  aws lambda update-function-code --function-name $LAMBDA --zip-file "fileb://$ZIP" >/dev/null
fi
aws lambda wait function-active-v2 --function-name $LAMBDA
aws lambda wait function-updated-v2 --function-name $LAMBDA
aws lambda put-function-event-invoke-config --function-name $LAMBDA --maximum-retry-attempts 2 \
  --destination-config "OnFailure={Destination=$ARN_PREFIX:normalizer-dlq}" >/dev/null
LAMBDA_ARN="arn:aws:lambda:$AWS_REGION:$ACCOUNT:function:$LAMBDA"

rule() {
  local name=$1 pattern=$2 target=$3
  aws events put-rule --name "$name" --event-bus-name "$BUS" --event-pattern "$pattern" >/dev/null
  aws events put-targets --rule "$name" --event-bus-name "$BUS" \
    --targets "[{\"Id\":\"1\",\"Arn\":\"$target\",\"RetryPolicy\":{\"MaximumRetryAttempts\":10,\"MaximumEventAgeInSeconds\":3600}}]" >/dev/null
  log "rule $name -> ${target##*:}"
}

rule partner-event-received '{"source":["habitloop.integration"],"detail-type":["PartnerEventReceived"]}' "$LAMBDA_ARN"
rule partner-event-normalized '{"source":["habitloop.normalizer"],"detail-type":["PartnerEventNormalized"]}' "$ARN_PREFIX:activity-ingest-queue"
rule partner-event-status '{"source":["habitloop.normalizer"],"detail-type":["PartnerEventNormalized","PartnerEventRejected"]}' "$ARN_PREFIX:integration-status-queue"
rule partner-activity-logged '{"source":["habitloop.activity"],"detail-type":["ActivityLogged"],"detail":{"data":{"source":["PARTNER"]}}}' "$ARN_PREFIX:integration-status-queue"
rule activity-to-analytics '{"source":["habitloop.activity"],"detail-type":[{"prefix":"Activity"}]}' "$ARN_PREFIX:analytics-queue"
rule challenge-checkins '{"source":["habitloop.activity"],"detail-type":["ActivityLogged"],"detail":{"data":{"challengeId":[{"exists":true}]}}}' "$ARN_PREFIX:challenge-feed-queue"

aws lambda add-permission --function-name $LAMBDA --statement-id eventbridge-partner-received \
  --action lambda:InvokeFunction --principal events.amazonaws.com \
  --source-arn "arn:aws:events:$AWS_REGION:$ACCOUNT:rule/$BUS/partner-event-received" >/dev/null 2>&1 || true
log "event layer ready"

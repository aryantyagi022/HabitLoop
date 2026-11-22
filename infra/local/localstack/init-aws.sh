#!/bin/bash
# Runs inside LocalStack once it is ready. Recreates the same event-driven wiring we build in AWS:
# EventBridge bus + rules -> SQS queues (each with a DLQ) / Lambda, and the DynamoDB analytics table.
set -euo pipefail

REGION=us-east-1
ACCOUNT=000000000000
BUS=habitloop-bus
LAMBDA=habitloop-event-normalizer

queue() { # queue <name>: creates <name>-dlq and <name> with a redrive policy (5 attempts, then DLQ)
  local name=$1
  awslocal sqs create-queue --queue-name "$name-dlq" >/dev/null
  cat > /tmp/attrs.json <<EOF
{"VisibilityTimeout":"30","RedrivePolicy":"{\"deadLetterTargetArn\":\"arn:aws:sqs:$REGION:$ACCOUNT:$name-dlq\",\"maxReceiveCount\":\"5\"}"}
EOF
  awslocal sqs create-queue --queue-name "$name" --attributes file:///tmp/attrs.json >/dev/null
  echo "queue  $name (+dlq)"
}

rule() { # rule <name> <pattern-json> <target-arn>
  awslocal events put-rule --name "$1" --event-bus-name $BUS --event-pattern "$2" >/dev/null
  awslocal events put-targets --rule "$1" --event-bus-name $BUS --targets "Id=1,Arn=$3" >/dev/null
  echo "rule   $1 -> ${3##*:}"
}
sqs_arn() { echo "arn:aws:sqs:$REGION:$ACCOUNT:$1"; }

awslocal events create-event-bus --name $BUS >/dev/null
echo "bus    $BUS"

queue activity-ingest-queue
queue integration-status-queue
queue analytics-queue
queue challenge-feed-queue
awslocal sqs create-queue --queue-name normalizer-dlq >/dev/null

awslocal dynamodb create-table --table-name habitloop-analytics \
  --attribute-definitions AttributeName=PK,AttributeType=S AttributeName=SK,AttributeType=S \
  --key-schema AttributeName=PK,KeyType=HASH AttributeName=SK,KeyType=RANGE \
  --billing-mode PAY_PER_REQUEST >/dev/null
awslocal dynamodb update-time-to-live --table-name habitloop-analytics \
  --time-to-live-specification Enabled=true,AttributeName=ttl >/dev/null
echo "table  habitloop-analytics"

awslocal lambda create-function --function-name $LAMBDA --runtime python3.12 \
  --handler handler.lambda_handler --zip-file fileb:///opt/lambdas/event-normalizer.zip \
  --role arn:aws:iam::$ACCOUNT:role/habitloop-normalizer-role --timeout 15 \
  --environment "Variables={EVENT_BUS_NAME=$BUS,EVENTS_ENDPOINT_URL=http://localstack:4566}" >/dev/null
awslocal lambda wait function-active-v2 --function-name $LAMBDA
# Async invokes from EventBridge: retry twice, then park the event in normalizer-dlq
awslocal lambda put-function-event-invoke-config --function-name $LAMBDA --maximum-retry-attempts 2 \
  --destination-config "OnFailure={Destination=$(sqs_arn normalizer-dlq)}" >/dev/null
echo "lambda $LAMBDA"

rule partner-event-received \
  '{"source":["habitloop.integration"],"detail-type":["PartnerEventReceived"]}' \
  "arn:aws:lambda:$REGION:$ACCOUNT:function:$LAMBDA"
rule partner-event-normalized \
  '{"source":["habitloop.normalizer"],"detail-type":["PartnerEventNormalized"]}' \
  "$(sqs_arn activity-ingest-queue)"
rule partner-event-status \
  '{"source":["habitloop.normalizer"],"detail-type":["PartnerEventNormalized","PartnerEventRejected"]}' \
  "$(sqs_arn integration-status-queue)"
rule partner-activity-logged \
  '{"source":["habitloop.activity"],"detail-type":["ActivityLogged"],"detail":{"data":{"source":["PARTNER"]}}}' \
  "$(sqs_arn integration-status-queue)"
rule activity-to-analytics \
  '{"source":["habitloop.activity"],"detail-type":[{"prefix":"Activity"}]}' \
  "$(sqs_arn analytics-queue)"
rule challenge-checkins \
  '{"source":["habitloop.activity"],"detail-type":["ActivityLogged"],"detail":{"data":{"challengeId":[{"exists":true}]}}}' \
  "$(sqs_arn challenge-feed-queue)"

touch /tmp/habitloop-ready
echo "HabitLoop LocalStack resources ready"

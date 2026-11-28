#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"
ALERT_EMAIL=${ALERT_EMAIL:?set ALERT_EMAIL}
NS=HabitLoop
LB=${ALB_ARN#*loadbalancer/}
RULES=(activity-to-analytics challenge-checkins partner-activity-logged partner-event-normalized partner-event-received partner-event-status)
QUEUES=(activity-ingest-queue integration-status-queue analytics-queue challenge-feed-queue)

log "SNS topic $APP-alerts -> $ALERT_EMAIL"
TOPIC_ARN=$(aws sns create-topic --name $APP-alerts --tags Key=Project,Value=$APP --query TopicArn --output text)
save TOPIC_ARN "$TOPIC_ARN"
aws sns set-topic-attributes --topic-arn "$TOPIC_ARN" --attribute-name Policy --attribute-value "$(cat <<JSON
{"Version":"2012-10-17","Statement":[
 {"Sid":"Owner","Effect":"Allow","Principal":{"AWS":"arn:aws:iam::$ACCOUNT:root"},"Action":["sns:Publish","sns:Subscribe","sns:GetTopicAttributes","sns:SetTopicAttributes","sns:ListSubscriptionsByTopic","sns:DeleteTopic"],"Resource":"$TOPIC_ARN"},
 {"Sid":"CloudWatchAlarms","Effect":"Allow","Principal":{"Service":"cloudwatch.amazonaws.com"},"Action":"sns:Publish","Resource":"$TOPIC_ARN","Condition":{"ArnLike":{"aws:SourceArn":"arn:aws:cloudwatch:$AWS_REGION:$ACCOUNT:alarm:$APP-*"}}},
 {"Sid":"EcsTaskStopped","Effect":"Allow","Principal":{"Service":"events.amazonaws.com"},"Action":"sns:Publish","Resource":"$TOPIC_ARN","Condition":{"ArnEquals":{"aws:SourceArn":"arn:aws:events:$AWS_REGION:$ACCOUNT:rule/$APP-ecs-task-stopped"}}}]}
JSON
)"
if ! aws sns list-subscriptions-by-topic --topic-arn "$TOPIC_ARN" --query "Subscriptions[].Endpoint" --output text | grep -qx "$ALERT_EMAIL"; then
  aws sns subscribe --topic-arn "$TOPIC_ARN" --protocol email --notification-endpoint "$ALERT_EMAIL" >/dev/null
  log "confirmation email sent to $ALERT_EMAIL"
fi

log "metric filters: AuthFailures, ServiceErrors"
for s in "${SERVICES[@]}"; do
  aws logs put-metric-filter --log-group-name /ecs/$APP/$s --filter-name auth-failures \
    --filter-pattern '"AUTH_FAILURE"' \
    --metric-transformations metricName=AuthFailures,metricNamespace=$NS,metricValue=1,defaultValue=0
  aws logs put-metric-filter --log-group-name /ecs/$APP/$s --filter-name service-errors \
    --filter-pattern '"ERROR ["' \
    --metric-transformations metricName=ServiceErrors,metricNamespace=$NS,metricValue=1,defaultValue=0
done

log "EventBridge rule: ECS task stopped -> SNS (service restarts)"
aws events put-rule --name $APP-ecs-task-stopped --state ENABLED --tags Key=Project,Value=$APP \
  --event-pattern "{\"source\":[\"aws.ecs\"],\"detail-type\":[\"ECS Task State Change\"],\"detail\":{\"clusterArn\":[\"arn:aws:ecs:$AWS_REGION:$ACCOUNT:cluster/$CLUSTER\"],\"lastStatus\":[\"STOPPED\"]}}" >/dev/null
aws events put-targets --rule $APP-ecs-task-stopped --targets "[{\"Id\":\"sns\",\"Arn\":\"$TOPIC_ARN\",\"InputTransformer\":{\"InputPathsMap\":{\"group\":\"$.detail.group\",\"reason\":\"$.detail.stoppedReason\",\"task\":\"$.detail.taskArn\"},\"InputTemplate\":\"\\\"HabitLoop task stopped in <group>: <reason> (<task>)\\\"\"}}]" >/dev/null

log "CloudWatch alarms"
python3 - "$NS" "$LB" "$TOPIC_ARN" "$CLUSTER" "${SERVICES[*]}" "${QUEUES[*]}" > /tmp/hl-alarms.json <<'PY'
import json, sys
ns, lb, topic, cluster, services, queues = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4], sys.argv[5].split(), sys.argv[6].split()

def m(id, namespace, name, dims, stat="Sum", period=300, ret=False):
    return {"Id": id, "ReturnData": ret, "MetricStat": {"Metric": {"Namespace": namespace, "MetricName": name,
            "Dimensions": [{"Name": k, "Value": v} for k, v in dims.items()]}, "Period": period, "Stat": stat}}

def expr(e, label, metrics):
    return metrics + [{"Id": "e1", "Expression": e, "Label": label, "ReturnData": True}]

alb = {"LoadBalancer": lb}
alarms = [
  dict(name="alb-5xx", desc="ALB or target 5xx responses (API failures)", threshold=5,
       metrics=expr("FILL(m1,0)+FILL(m2,0)", "5xx", [m("m1", "AWS/ApplicationELB", "HTTPCode_Target_5XX_Count", alb),
                                                    m("m2", "AWS/ApplicationELB", "HTTPCode_ELB_5XX_Count", alb)])),
  dict(name="alb-latency-p95", desc="p95 target response time above 2s", threshold=2, op="GreaterThanThreshold",
       metrics=[m("m1", "AWS/ApplicationELB", "TargetResponseTime", alb, "p95", ret=True)]),
  dict(name="alb-unhealthy-targets", desc="A service has unhealthy targets (crash/restart loop)", threshold=1, periods=2,
       metrics=[m("m1", "AWS/ApplicationELB", "UnHealthyHostCount", alb, "Maximum", 60, ret=True)]),
  dict(name="auth-failures", desc="Spike of authentication failures (401s, bad credentials)", threshold=20,
       metrics=[m("m1", ns, "AuthFailures", {}, ret=True)]),
  dict(name="service-errors", desc="ERROR-level log lines across services", threshold=10,
       metrics=[m("m1", ns, "ServiceErrors", {}, ret=True)]),
  dict(name="ecs-cpu-high", desc="Max service CPU above 85%", threshold=85, op="GreaterThanThreshold",
       metrics=expr("MAX([" + ",".join(f"c{i}" for i in range(len(services))) + "])", "max cpu",
                    [m(f"c{i}", "AWS/ECS", "CPUUtilization", {"ClusterName": cluster, "ServiceName": s}, "Average")
                     for i, s in enumerate(services)])),
  dict(name="dlq-messages", desc="Events landed in a dead-letter queue", threshold=1,
       metrics=expr("MAX([" + ",".join(f"q{i}" for i in range(len(queues))) + "])", "dlq depth",
                    [m(f"q{i}", "AWS/SQS", "ApproximateNumberOfMessagesVisible", {"QueueName": f"{q}-dlq"}, "Maximum")
                     for i, q in enumerate(queues)])),
  dict(name="queue-age", desc="Oldest message waiting more than 5 minutes (consumer stuck)", threshold=300,
       op="GreaterThanThreshold",
       metrics=expr("MAX([" + ",".join(f"q{i}" for i in range(len(queues))) + "])", "oldest msg age",
                    [m(f"q{i}", "AWS/SQS", "ApproximateAgeOfOldestMessage", {"QueueName": q}, "Maximum")
                     for i, q in enumerate(queues)])),
  dict(name="lambda-errors", desc="Event normalizer Lambda errors", threshold=1,
       metrics=[m("m1", "AWS/Lambda", "Errors", {"FunctionName": "habitloop-event-normalizer"}, ret=True)]),
  dict(name="rds-cpu-high", desc="RDS CPU above 80%", threshold=80, op="GreaterThanThreshold",
       metrics=[m("m1", "AWS/RDS", "CPUUtilization", {"DBInstanceIdentifier": "habitloop-db"}, "Average", ret=True)]),
]
out = []
for a in alarms:
    out.append({"AlarmName": f"habitloop-{a['name']}", "AlarmDescription": a["desc"],
                "Metrics": a["metrics"], "Threshold": a["threshold"],
                "ComparisonOperator": a.get("op", "GreaterThanOrEqualToThreshold"),
                "EvaluationPeriods": a.get("periods", 1), "DatapointsToAlarm": a.get("periods", 1),
                "TreatMissingData": "notBreaching", "AlarmActions": [topic], "OKActions": [topic],
                "Tags": [{"Key": "Project", "Value": "habitloop"}]})
print(json.dumps(out))
PY
python3 -c "import json;[print(json.dumps(a)) for a in json.load(open('/tmp/hl-alarms.json'))]" | while read -r a; do
  echo "$a" > /tmp/hl-alarm.json
  aws cloudwatch put-metric-alarm --cli-input-json file:///tmp/hl-alarm.json
  echo "   $(python3 -c "import json;print(json.load(open('/tmp/hl-alarm.json'))['AlarmName'])")"
done

log "CloudWatch dashboard $APP-overview"
python3 - "$NS" "$LB" "$CLUSTER" "$AWS_REGION" "$BUS" "${SERVICES[*]}" "${QUEUES[*]}" "${RULES[*]}" "$ACCOUNT" > /tmp/hl-dash.json <<'PY'
import json, sys
ns, lb, cluster, region, bus = sys.argv[1:6]
services, queues, rules = sys.argv[6].split(), sys.argv[7].split(), sys.argv[8].split()
account = sys.argv[9]
alarm_names = [a["AlarmName"].removeprefix("habitloop-") for a in json.load(open("/tmp/hl-alarms.json"))]
W = []
def w(title, metrics, x, y, stat="Sum", period=300, width=8, view="timeSeries", stacked=False):
    W.append({"type": "metric", "x": x, "y": y, "width": width, "height": 6, "properties": {
        "title": title, "region": region, "stat": stat, "period": period, "view": view, "stacked": stacked,
        "metrics": metrics}})
W.append({"type": "text", "x": 0, "y": 0, "width": 24, "height": 2, "properties": {"markdown":
  "# HabitLoop operations\nCloudFront → ALB → ECS Fargate (6 services) → RDS / DynamoDB · EventBridge → SQS / Lambda"}})
w("ALB requests & 5xx", [["AWS/ApplicationELB", "RequestCount", "LoadBalancer", lb],
                         [".", "HTTPCode_Target_5XX_Count", ".", "."], [".", "HTTPCode_Target_4XX_Count", ".", "."],
                         [".", "HTTPCode_ELB_5XX_Count", ".", "."]], 0, 2)
w("ALB latency (p50 / p95)", [["AWS/ApplicationELB", "TargetResponseTime", "LoadBalancer", lb, {"stat": "p50"}],
                              ["...", {"stat": "p95"}]], 8, 2, stat="p95")
w("Auth failures & service errors", [[ns, "AuthFailures"], [ns, "ServiceErrors"]], 16, 2)
w("ECS CPU % per service", [["AWS/ECS", "CPUUtilization", "ClusterName", cluster, "ServiceName", s] for s in services],
  0, 8, stat="Average", width=12)
w("ECS memory % per service", [["AWS/ECS", "MemoryUtilization", "ClusterName", cluster, "ServiceName", s] for s in services],
  12, 8, stat="Average", width=12)
w("SQS queue depth", [["AWS/SQS", "ApproximateNumberOfMessagesVisible", "QueueName", q] for q in queues], 0, 14,
  stat="Maximum")
w("Dead-letter queues", [["AWS/SQS", "ApproximateNumberOfMessagesVisible", "QueueName", f"{q}-dlq"] for q in queues],
  8, 14, stat="Maximum")
w("Oldest message age (s)", [["AWS/SQS", "ApproximateAgeOfOldestMessage", "QueueName", q] for q in queues], 16, 14,
  stat="Maximum")
w("EventBridge rule invocations / failures",
  [["AWS/Events", "Invocations", "EventBusName", bus, "RuleName", r] for r in rules] +
  [["AWS/Events", "FailedInvocations", "EventBusName", bus, "RuleName", r] for r in rules], 0, 20)
w("Lambda normalizer", [["AWS/Lambda", "Invocations", "FunctionName", "habitloop-event-normalizer"],
                        [".", "Errors", ".", "."], [".", "Throttles", ".", "."]], 8, 20)
w("Lambda duration (p95 ms)", [["AWS/Lambda", "Duration", "FunctionName", "habitloop-event-normalizer"]], 16, 20,
  stat="p95")
w("RDS CPU & connections", [["AWS/RDS", "CPUUtilization", "DBInstanceIdentifier", "habitloop-db"],
                            [".", "DatabaseConnections", ".", ".", {"yAxis": "right"}]], 0, 26, stat="Average")
w("DynamoDB analytics capacity", [["AWS/DynamoDB", "ConsumedReadCapacityUnits", "TableName", "habitloop-analytics"],
                                  [".", "ConsumedWriteCapacityUnits", ".", "."]], 8, 26)
W.append({"type": "alarm", "x": 16, "y": 26, "width": 8, "height": 6, "properties": {"title": "Alarm status",
  "alarms": [f"arn:aws:cloudwatch:{region}:{account}:alarm:habitloop-{a}" for a in alarm_names]}})
logs = " | ".join([f"SOURCE '/ecs/habitloop/{s}'" for s in services])
W.append({"type": "log", "x": 0, "y": 32, "width": 24, "height": 6, "properties": {"region": region,
  "title": "Recent warnings / errors (all services)", "view": "table",
  "query": logs + " | fields @timestamp, @log, @message | filter @message like / (WARN|ERROR) +\\[/ | sort @timestamp desc | limit 50"}})
print(json.dumps({"widgets": W}))
PY
aws cloudwatch put-dashboard --dashboard-name $APP-overview --dashboard-body file:///tmp/hl-dash.json >/dev/null

log "done: https://$AWS_REGION.console.aws.amazon.com/cloudwatch/home?region=$AWS_REGION#dashboards/dashboard/$APP-overview"

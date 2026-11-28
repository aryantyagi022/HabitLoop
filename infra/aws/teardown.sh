#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"
set +e
[[ "${CONFIRM:-}" == "yes" ]] || { echo "This deletes every HabitLoop resource in $ACCOUNT/$AWS_REGION. Re-run with CONFIRM=yes"; exit 1; }
q() { "$@" >/dev/null 2>&1; }

if [[ -n "${CF_ID:-}" ]]; then
  log "CloudFront distribution $CF_ID (disable, wait, delete)"
  aws cloudfront get-distribution-config --id "$CF_ID" > /tmp/hl-cf.json
  ETAG=$(python3 -c "import json;print(json.load(open('/tmp/hl-cf.json'))['ETag'])")
  python3 -c "import json;d=json.load(open('/tmp/hl-cf.json'))['DistributionConfig'];d['Enabled']=False;json.dump(d,open('/tmp/hl-cf-off.json','w'))"
  q aws cloudfront update-distribution --id "$CF_ID" --if-match "$ETAG" --distribution-config file:///tmp/hl-cf-off.json
  aws cloudfront wait distribution-deployed --id "$CF_ID"
  q aws cloudfront delete-distribution --id "$CF_ID" --if-match "$(aws cloudfront get-distribution --id "$CF_ID" --query ETag --output text)"
fi
log "CloudFront function, OAC, S3 bucket"
q aws cloudfront delete-function --name $APP-spa-rewrite --if-match "$(aws cloudfront describe-function --name $APP-spa-rewrite --query ETag --output text 2>/dev/null)"
[[ -n "${OAC_ID:-}" ]] && q aws cloudfront delete-origin-access-control --id "$OAC_ID" --if-match "$(aws cloudfront get-origin-access-control --id "$OAC_ID" --query ETag --output text 2>/dev/null)"
[[ -n "${BUCKET:-}" ]] && q aws s3 rb "s3://$BUCKET" --force

log "ECS services, Cloud Map, cluster"
for s in "${SERVICES[@]}"; do
  q aws application-autoscaling deregister-scalable-target --service-namespace ecs --scalable-dimension ecs:service:DesiredCount --resource-id "service/$CLUSTER/$s"
  q aws ecs delete-service --cluster $CLUSTER --service "$s" --force
done
aws ecs wait services-inactive --cluster $CLUSTER --services "${SERVICES[@]}" 2>/dev/null
for s in "${SERVICES[@]}"; do
  for td in $(aws ecs list-task-definitions --family-prefix "$APP-$s" --query taskDefinitionArns --output text); do
    q aws ecs deregister-task-definition --task-definition "$td"
    q aws ecs delete-task-definitions --task-definitions "$td"
  done
done
for sd in $(aws servicediscovery list-services --query "Services[?NamespaceId=='${NS_ID:-none}'].Id" --output text 2>/dev/null); do
  q aws servicediscovery delete-service --id "$sd"
done
[[ -n "${NS_ID:-}" ]] && q aws servicediscovery delete-namespace --id "$NS_ID"
q aws ecs delete-cluster --cluster $CLUSTER

log "ALB and target groups"
if [[ -n "${ALB_ARN:-}" ]]; then
  q aws elbv2 delete-load-balancer --load-balancer-arn "$ALB_ARN"
  aws elbv2 wait load-balancers-deleted --load-balancer-arns "$ALB_ARN" 2>/dev/null
  sleep 10
fi
for tg in "${TG_USER:-}" "${TG_ACTIVITY:-}" "${TG_CHALLENGE:-}" "${TG_INTEGRATION:-}" "${TG_ANALYTICS:-}" "${TG_RECOMMENDATION:-}"; do
  [[ -n "$tg" ]] && q aws elbv2 delete-target-group --target-group-arn "$tg"
done

log "CloudWatch alarms, dashboard, SNS, log groups"
ALARMS=$(aws cloudwatch describe-alarms --alarm-name-prefix $APP- --query "MetricAlarms[].AlarmName" --output text)
[[ -n "$ALARMS" ]] && q aws cloudwatch delete-alarms --alarm-names $ALARMS
q aws cloudwatch delete-dashboards --dashboard-names $APP-overview
q aws events remove-targets --rule $APP-ecs-task-stopped --ids sns
q aws events delete-rule --name $APP-ecs-task-stopped
[[ -n "${TOPIC_ARN:-}" ]] && q aws sns delete-topic --topic-arn "$TOPIC_ARN"
for lg in $(aws logs describe-log-groups --log-group-name-prefix /ecs/$APP --query "logGroups[].logGroupName" --output text) /aws/lambda/$LAMBDA; do
  q aws logs delete-log-group --log-group-name "$lg"
done

log "EventBridge rules, bus, Lambda, SQS"
for r in $(aws events list-rules --event-bus-name $BUS --query "Rules[].Name" --output text 2>/dev/null); do
  q aws events remove-targets --rule "$r" --event-bus-name $BUS --ids 1
  q aws events delete-rule --name "$r" --event-bus-name $BUS
done
q aws events delete-event-bus --name $BUS
q aws lambda delete-function --function-name $LAMBDA
for qn in activity-ingest-queue integration-status-queue analytics-queue challenge-feed-queue; do
  for n in "$qn" "$qn-dlq"; do
    url=$(aws sqs get-queue-url --queue-name "$n" --query QueueUrl --output text 2>/dev/null) && q aws sqs delete-queue --queue-url "$url"
  done
done
url=$(aws sqs get-queue-url --queue-name normalizer-dlq --query QueueUrl --output text 2>/dev/null) && q aws sqs delete-queue --queue-url "$url"

log "IAM roles"
for role in $(aws iam list-roles --query "Roles[?starts_with(RoleName,'$APP-')].RoleName" --output text); do
  for p in $(aws iam list-attached-role-policies --role-name "$role" --query "AttachedPolicies[].PolicyArn" --output text); do
    q aws iam detach-role-policy --role-name "$role" --policy-arn "$p"
  done
  for p in $(aws iam list-role-policies --role-name "$role" --query PolicyNames --output text); do
    q aws iam delete-role-policy --role-name "$role" --policy-name "$p"
  done
  q aws iam delete-role --role-name "$role"
done

log "RDS, DynamoDB, Secrets Manager, ECR"
q aws rds delete-db-instance --db-instance-identifier $APP-db --skip-final-snapshot --delete-automated-backups
q aws dynamodb delete-table --table-name $TABLE
for s in db jwt origin-verify; do q aws secretsmanager delete-secret --secret-id "$APP/$s" --force-delete-without-recovery; done
for s in "${SERVICES[@]}"; do q aws ecr delete-repository --repository-name "$APP/$s" --force; done
aws rds wait db-instance-deleted --db-instance-identifier $APP-db 2>/dev/null
q aws rds delete-db-subnet-group --db-subnet-group-name $APP-db-subnets

if [[ -n "${VPC_ID:-}" ]]; then
  log "network: endpoints, NAT, EIP, IGW, subnets, routes, NACL, SGs, VPC"
  EPS=$(aws ec2 describe-vpc-endpoints --filters Name=vpc-id,Values="$VPC_ID" --query "VpcEndpoints[].VpcEndpointId" --output text)
  [[ -n "$EPS" ]] && q aws ec2 delete-vpc-endpoints --vpc-endpoint-ids $EPS
  if [[ -n "${NAT_ID:-}" ]]; then
    q aws ec2 delete-nat-gateway --nat-gateway-id "$NAT_ID"
    aws ec2 wait nat-gateway-deleted --nat-gateway-ids "$NAT_ID" 2>/dev/null
  fi
  [[ -n "${EIP_ALLOC:-}" ]] && q aws ec2 release-address --allocation-id "$EIP_ALLOC"
  for i in 1 2 3 4 5 6; do
    [[ -z "$(aws ec2 describe-network-interfaces --filters Name=vpc-id,Values="$VPC_ID" --query 'NetworkInterfaces[].NetworkInterfaceId' --output text)" ]] && break
    sleep 20
  done
  if [[ -n "${IGW_ID:-}" ]]; then
    q aws ec2 detach-internet-gateway --internet-gateway-id "$IGW_ID" --vpc-id "$VPC_ID"
    q aws ec2 delete-internet-gateway --internet-gateway-id "$IGW_ID"
  fi
  for sn in $(aws ec2 describe-subnets --filters Name=vpc-id,Values="$VPC_ID" --query "Subnets[].SubnetId" --output text); do
    q aws ec2 delete-subnet --subnet-id "$sn"
  done
  for rt in $(aws ec2 describe-route-tables --filters Name=vpc-id,Values="$VPC_ID" --query "RouteTables[?!Associations[?Main]].RouteTableId" --output text); do
    q aws ec2 delete-route-table --route-table-id "$rt"
  done
  for acl in $(aws ec2 describe-network-acls --filters Name=vpc-id,Values="$VPC_ID" Name=default,Values=false --query "NetworkAcls[].NetworkAclId" --output text); do
    q aws ec2 delete-network-acl --network-acl-id "$acl"
  done
  for sg in "${SG_DB:-}" "${SG_APP:-}" "${SG_ALB:-}"; do [[ -n "$sg" ]] && q aws ec2 delete-security-group --group-id "$sg"; done
  q aws ec2 delete-vpc --vpc-id "$VPC_ID"
fi

if aws ec2 describe-vpcs --vpc-ids "${VPC_ID:-none}" >/dev/null 2>&1; then
  echo "VPC still present (dependencies may be draining). Re-run: CONFIRM=yes $0"
else
  : > "$STATE"
  log "teardown complete"
fi

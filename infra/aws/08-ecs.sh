#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"
REG="$ACCOUNT.dkr.ecr.$AWS_REGION.amazonaws.com"
aws iam create-service-linked-role --aws-service-name ecs.amazonaws.com >/dev/null 2>&1 || true

if [[ "$(aws ecs describe-clusters --clusters $CLUSTER --query 'clusters[0].status' --output text)" != ACTIVE ]]; then
  log "ECS cluster $CLUSTER (Fargate + Fargate Spot)"
  aws ecs create-cluster --cluster-name $CLUSTER --capacity-providers FARGATE FARGATE_SPOT \
    --default-capacity-provider-strategy capacityProvider=FARGATE_SPOT,weight=1 \
    --settings name=containerInsights,value=disabled --tags key=Project,value=$APP >/dev/null
fi

if [[ -z "${NS_ID:-}" ]]; then
  log "Cloud Map private namespace $NAMESPACE"
  op=$(aws servicediscovery create-private-dns-namespace --name $NAMESPACE --vpc "$VPC_ID" --query OperationId --output text)
  until [[ "$(aws servicediscovery get-operation --operation-id "$op" --query Operation.Status --output text)" == SUCCESS ]]; do sleep 5; done
  save NS_ID "$(aws servicediscovery get-operation --operation-id "$op" --query 'Operation.Targets.NAMESPACE' --output text)"
fi

url() { echo "http://$1.$NAMESPACE:${PORT[$1]}"; }

env_for() {
  local s=$1
  echo "PORT=${PORT[$s]} AWS_REGION=$AWS_REGION EVENTS_ENABLED=true EVENT_BUS_NAME=$BUS"
  [[ $s != analytics-service ]] && echo "DB_URL=jdbc:postgresql://$DB_HOST:5432/habitloop?sslmode=require"
  case $s in
    user-service) echo "EVENTS_ENABLED=false" ;;
    activity-service) echo "CHALLENGE_SERVICE_URL=$(url challenge-service) ACTIVITY_INGEST_QUEUE_URL=$Q_ACTIVITY_INGEST" ;;
    challenge-service) echo "CHALLENGE_FEED_QUEUE_URL=$Q_CHALLENGE_FEED" ;;
    integration-service) echo "ACTIVITY_SERVICE_URL=$(url activity-service) INTEGRATION_STATUS_QUEUE_URL=$Q_INTEGRATION_STATUS" ;;
    analytics-service) echo "ANALYTICS_TABLE=$TABLE ANALYTICS_QUEUE_URL=$Q_ANALYTICS ANALYTICS_CREATE_TABLE=false" ;;
    recommendation-service) echo "ANALYTICS_SERVICE_URL=$(url analytics-service) ACTIVITY_SERVICE_URL=$(url activity-service)" ;;
  esac
}

for s in "${SERVICES[@]}"; do
  short=${s%-service}
  LG=/ecs/$APP/$s
  aws logs create-log-group --log-group-name "$LG" --tags Project=$APP 2>/dev/null || true
  aws logs put-retention-policy --log-group-name "$LG" --retention-in-days 3

  python3 - "$s" "$(env_for "$s" | tr '\n' ' ')" > /tmp/hl-td.json <<PY
import json, sys
s, env = sys.argv[1], sys.argv[2].split()
envmap = dict(e.split("=", 1) for e in env)
secrets = [{"name": "JWT_SECRET", "valueFrom": "$SECRET_JWT_ARN"}]
if s != "analytics-service":
    secrets += [{"name": "DB_USERNAME", "valueFrom": "$SECRET_DB_ARN:username::"},
                {"name": "DB_PASSWORD", "valueFrom": "$SECRET_DB_ARN:password::"}]
port = int(envmap["PORT"])
print(json.dumps({
  "family": f"$APP-{s}",
  "networkMode": "awsvpc",
  "requiresCompatibilities": ["FARGATE"],
  "cpu": "512", "memory": "1024",
  "runtimePlatform": {"cpuArchitecture": "X86_64", "operatingSystemFamily": "LINUX"},
  "executionRoleArn": "$EXEC_ROLE_ARN",
  "taskRoleArn": f"arn:aws:iam::$ACCOUNT:role/$APP-{s.removesuffix('-service')}-task-role",
  "containerDefinitions": [{
    "name": s, "image": f"$REG/$APP/{s}:$IMAGE_TAG", "essential": True,
    "portMappings": [{"containerPort": port, "protocol": "tcp"}],
    "environment": [{"name": k, "value": v} for k, v in envmap.items()],
    "secrets": secrets,
    "readonlyRootFilesystem": False,
    "logConfiguration": {"logDriver": "awslogs", "options": {
      "awslogs-group": "$LG", "awslogs-region": "$AWS_REGION", "awslogs-stream-prefix": "ecs"}}
  }],
  "tags": [{"key": "Project", "value": "$APP"}]
}))
PY
  TD=$(aws ecs register-task-definition --cli-input-json file:///tmp/hl-td.json --query taskDefinition.taskDefinitionArn --output text)

  key="SD_$(echo "$short" | tr a-z A-Z)"
  if [[ -z "${!key:-}" ]]; then
    save "$key" "$(aws servicediscovery create-service --name "$s" --namespace-id "$NS_ID" \
      --dns-config 'RoutingPolicy=MULTIVALUE,DnsRecords=[{Type=A,TTL=10}]' \
      --health-check-custom-config FailureThreshold=1 --query Service.Arn --output text)"
  fi

  tg="TG_$(echo "$short" | tr a-z A-Z)"
  status=$(aws ecs describe-services --cluster $CLUSTER --services "$s" --query 'services[0].status' --output text 2>/dev/null || true)
  if [[ "$status" != ACTIVE ]]; then
    log "ECS service $s"
    aws ecs create-service --cluster $CLUSTER --service-name "$s" --task-definition "$TD" --desired-count 1 \
      --capacity-provider-strategy capacityProvider=FARGATE_SPOT,weight=1 \
      --network-configuration "awsvpcConfiguration={subnets=[$APP_A,$APP_B],securityGroups=[$SG_APP],assignPublicIp=DISABLED}" \
      --load-balancers "targetGroupArn=${!tg},containerName=$s,containerPort=${PORT[$s]}" \
      --service-registries "registryArn=${!key}" \
      --health-check-grace-period-seconds 300 \
      --deployment-configuration "minimumHealthyPercent=100,maximumPercent=200,deploymentCircuitBreaker={enable=true,rollback=true}" \
      --propagate-tags SERVICE --tags key=Project,value=$APP >/dev/null
  else
    log "update ECS service $s"
    aws ecs update-service --cluster $CLUSTER --service "$s" --task-definition "$TD" --force-new-deployment >/dev/null
  fi

  aws application-autoscaling register-scalable-target --service-namespace ecs --scalable-dimension ecs:service:DesiredCount \
    --resource-id "service/$CLUSTER/$s" --min-capacity 1 --max-capacity 2 >/dev/null
  aws application-autoscaling put-scaling-policy --service-namespace ecs --scalable-dimension ecs:service:DesiredCount \
    --resource-id "service/$CLUSTER/$s" --policy-name cpu-target-70 --policy-type TargetTrackingScaling \
    --target-tracking-scaling-policy-configuration '{"TargetValue":70,"PredefinedMetricSpecification":{"PredefinedMetricType":"ECSServiceAverageCPUUtilization"},"ScaleOutCooldown":60,"ScaleInCooldown":300}' >/dev/null
done

if [[ "${1:-}" == "--wait" ]]; then
  log "waiting for services to become stable"
  aws ecs wait services-stable --cluster $CLUSTER --services "${SERVICES[@]}"
fi
log "ECS deployed"

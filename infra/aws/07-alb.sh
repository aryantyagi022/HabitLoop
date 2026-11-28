#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"
ORIGIN_SECRET=$(aws secretsmanager get-secret-value --secret-id habitloop/origin-verify --query SecretString --output text)

if [[ -z "${ALB_ARN:-}" ]]; then
  log "internet-facing ALB in public subnets"
  save ALB_ARN "$(aws elbv2 create-load-balancer --name habitloop-alb --type application --scheme internet-facing \
    --subnets "$PUB_A" "$PUB_B" --security-groups "$SG_ALB" --tags Key=Project,Value=$APP \
    --query 'LoadBalancers[0].LoadBalancerArn' --output text)"
  aws elbv2 modify-load-balancer-attributes --load-balancer-arn "$ALB_ARN" \
    --attributes Key=routing.http.drop_invalid_header_fields.enabled,Value=true >/dev/null
fi
save ALB_DNS "$(aws elbv2 describe-load-balancers --load-balancer-arns "$ALB_ARN" --query 'LoadBalancers[0].DNSName' --output text)"

declare -A PATHS=(
  [user-service]='"/api/auth*","/api/users*","/api/tenants*"'
  [activity-service]='"/api/activities*"'
  [challenge-service]='"/api/challenges*"'
  [integration-service]='"/api/integrations*","/api/webhooks*"'
  [analytics-service]='"/api/analytics*"'
  [recommendation-service]='"/api/recommendations*"'
)

for s in "${SERVICES[@]}"; do
  key="TG_$(echo "${s%-service}" | tr a-z A-Z)"
  if [[ -z "${!key:-}" ]]; then
    log "target group $s :${PORT[$s]}"
    save "$key" "$(aws elbv2 create-target-group --name "hl-${s%-service}" --protocol HTTP --port "${PORT[$s]}" \
      --vpc-id "$VPC_ID" --target-type ip --health-check-path /actuator/health --health-check-interval-seconds 30 \
      --healthy-threshold-count 2 --unhealthy-threshold-count 3 --matcher HttpCode=200 --tags Key=Project,Value=$APP \
      --query 'TargetGroups[0].TargetGroupArn' --output text)"
    aws elbv2 modify-target-group-attributes --target-group-arn "${!key}" \
      --attributes Key=deregistration_delay.timeout_seconds,Value=15 >/dev/null
  fi
done

if [[ -z "${LISTENER_ARN:-}" ]]; then
  log "HTTP listener (default 403 unless request came through CloudFront)"
  save LISTENER_ARN "$(aws elbv2 create-listener --load-balancer-arn "$ALB_ARN" --protocol HTTP --port 80 \
    --default-actions '[{"Type":"fixed-response","FixedResponseConfig":{"StatusCode":"403","ContentType":"application/json","MessageBody":"{\"error\":\"forbidden\"}"}}]' \
    --query 'Listeners[0].ListenerArn' --output text)"
fi

prio=10
for s in "${SERVICES[@]}"; do
  key="TG_$(echo "${s%-service}" | tr a-z A-Z)"
  cond="[{\"Field\":\"path-pattern\",\"PathPatternConfig\":{\"Values\":[${PATHS[$s]}]}},{\"Field\":\"http-header\",\"HttpHeaderConfig\":{\"HttpHeaderName\":\"X-Origin-Verify\",\"Values\":[\"$ORIGIN_SECRET\"]}}]"
  existing=$(aws elbv2 describe-rules --listener-arn "$LISTENER_ARN" --query "Rules[?Priority=='$prio'].RuleArn" --output text)
  if [[ -z "$existing" ]]; then
    aws elbv2 create-rule --listener-arn "$LISTENER_ARN" --priority $prio --conditions "$cond" \
      --actions "Type=forward,TargetGroupArn=${!key}" >/dev/null
  else
    aws elbv2 modify-rule --rule-arn "$existing" --conditions "$cond" --actions "Type=forward,TargetGroupArn=${!key}" >/dev/null
  fi
  log "rule $prio -> $s"
  prio=$((prio + 10))
done
log "ALB ready: $ALB_DNS"

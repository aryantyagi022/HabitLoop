#!/usr/bin/env bash
set -euo pipefail

export AWS_PROFILE=${AWS_PROFILE:-habitloop}
export AWS_REGION=${AWS_REGION:-ap-south-1}
export AWS_DEFAULT_REGION=$AWS_REGION
export AWS_PAGER=""

APP=habitloop
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
STATE=$ROOT/infra/aws/.state.env
ACCOUNT=$(aws sts get-caller-identity --query Account --output text)
BUS=habitloop-bus
TABLE=habitloop-analytics
LAMBDA=habitloop-event-normalizer
NAMESPACE=habitloop.local
CLUSTER=habitloop
SERVICES=(user-service activity-service challenge-service integration-service analytics-service recommendation-service)

declare -A PORT=([user-service]=8081 [activity-service]=8082 [challenge-service]=8083 [integration-service]=8084 [analytics-service]=8085 [recommendation-service]=8086)

touch "$STATE"
source "$STATE"

save() {
  sed -i "/^$1=/d" "$STATE"
  echo "$1=$2" >> "$STATE"
  export "$1=$2"
}

tags() { echo "ResourceType=$1,Tags=[{Key=Name,Value=$2},{Key=Project,Value=$APP}]"; }

log() { printf '\033[1;32m==>\033[0m %s\n' "$*"; }

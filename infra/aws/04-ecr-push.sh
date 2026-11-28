#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"
REG="$ACCOUNT.dkr.ecr.$AWS_REGION.amazonaws.com"
TAG=${TAG:-$(git -C "$ROOT" rev-parse --short HEAD)}
LIFECYCLE='{"rules":[{"rulePriority":1,"description":"keep last 3","selection":{"tagStatus":"any","countType":"imageCountMoreThan","countNumber":3},"action":{"type":"expire"}}]}'

for s in "${SERVICES[@]}"; do
  repo="$APP/$s"
  if ! aws ecr describe-repositories --repository-names "$repo" >/dev/null 2>&1; then
    log "ECR repo $repo"
    aws ecr create-repository --repository-name "$repo" --image-scanning-configuration scanOnPush=true \
      --encryption-configuration encryptionType=AES256 --tags Key=Project,Value=$APP >/dev/null
    aws ecr put-lifecycle-policy --repository-name "$repo" --lifecycle-policy-text "$LIFECYCLE" >/dev/null
  fi
done

aws ecr get-login-password | docker login --username AWS --password-stdin "$REG" >/dev/null
[[ "${SKIP_BUILD:-}" == 1 ]] || (cd "$ROOT" && ./scripts/build.sh -q)

for s in "${SERVICES[@]}"; do
  log "push $s:$TAG"
  docker build -q -t "$REG/$APP/$s:$TAG" "$ROOT/services/$s" >/dev/null
  docker push -q "$REG/$APP/$s:$TAG" >/dev/null
done
save IMAGE_TAG "$TAG"
log "images pushed with tag $TAG"

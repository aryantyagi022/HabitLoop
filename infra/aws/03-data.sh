#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"

secret() {
  local key=$1 name=$2 value=$3 desc=$4
  if [[ -z "${!key:-}" ]]; then
    log "secret $name"
    save "$key" "$(aws secretsmanager create-secret --name "$name" --description "$desc" --secret-string "$value" \
      --tags Key=Project,Value=$APP --query ARN --output text)"
  fi
}
rand() { aws secretsmanager get-random-password --password-length "$1" --exclude-punctuation --query RandomPassword --output text; }

secret SECRET_DB_ARN  habitloop/db  "{\"username\":\"habitloop\",\"password\":\"$(rand 32)\"}" "RDS master credentials"
secret SECRET_JWT_ARN habitloop/jwt "$(rand 64)" "JWT signing key shared by all services"
secret SECRET_ORIGIN_ARN habitloop/origin-verify "$(rand 40)" "Header CloudFront sends to the ALB"

if ! aws rds describe-db-subnet-groups --db-subnet-group-name habitloop-db-subnets >/dev/null 2>&1; then
  log "DB subnet group (data subnets)"
  aws rds create-db-subnet-group --db-subnet-group-name habitloop-db-subnets --db-subnet-group-description "HabitLoop data tier" \
    --subnet-ids "$DATA_A" "$DATA_B" --tags Key=Project,Value=$APP >/dev/null
fi

if ! aws rds describe-db-instances --db-instance-identifier habitloop-db >/dev/null 2>&1; then
  log "RDS Postgres db.t4g.micro (takes ~10 min)"
  PW=$(aws secretsmanager get-secret-value --secret-id habitloop/db --query SecretString --output text | python3 -c 'import json,sys;print(json.load(sys.stdin)["password"])')
  VER=$(aws rds describe-db-engine-versions --engine postgres --query "DBEngineVersions[?starts_with(EngineVersion,'16.')].EngineVersion | [-1]" --output text)
  aws rds create-db-instance --db-instance-identifier habitloop-db --engine postgres --engine-version "$VER" \
    --db-instance-class db.t4g.micro --allocated-storage 20 --storage-type gp3 --storage-encrypted \
    --db-name habitloop --master-username habitloop --master-user-password "$PW" \
    --db-subnet-group-name habitloop-db-subnets --vpc-security-group-ids "$SG_DB" \
    --no-publicly-accessible --no-multi-az --backup-retention-period 1 --no-deletion-protection \
    --tags Key=Project,Value=$APP >/dev/null
fi

if ! aws dynamodb describe-table --table-name "$TABLE" >/dev/null 2>&1; then
  log "DynamoDB $TABLE (on-demand)"
  aws dynamodb create-table --table-name "$TABLE" \
    --attribute-definitions AttributeName=PK,AttributeType=S AttributeName=SK,AttributeType=S \
    --key-schema AttributeName=PK,KeyType=HASH AttributeName=SK,KeyType=RANGE \
    --billing-mode PAY_PER_REQUEST --sse-specification Enabled=true --tags Key=Project,Value=$APP >/dev/null
  aws dynamodb wait table-exists --table-name "$TABLE"
  aws dynamodb update-time-to-live --table-name "$TABLE" --time-to-live-specification Enabled=true,AttributeName=ttl >/dev/null
fi

if [[ "${1:-}" == "--wait" ]]; then
  log "waiting for RDS"
  aws rds wait db-instance-available --db-instance-identifier habitloop-db
  save DB_HOST "$(aws rds describe-db-instances --db-instance-identifier habitloop-db --query 'DBInstances[0].Endpoint.Address' --output text)"
fi
log "data tier requested"

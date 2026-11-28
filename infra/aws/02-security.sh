#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"

sg() {
  local key=$1 name=$2 desc=$3
  if [[ -z "${!key:-}" ]]; then
    log "security group $name"
    save "$key" "$(aws ec2 create-security-group --vpc-id "$VPC_ID" --group-name "$name" --description "$desc" \
      --tag-specifications "$(tags security-group "$name")" --query GroupId --output text)"
  fi
}
allow() { aws ec2 authorize-security-group-ingress --group-id "$1" --ip-permissions "$2" >/dev/null 2>&1 || true; }

sg SG_ALB habitloop-alb-sg "ALB - HTTP from CloudFront only"
sg SG_APP habitloop-app-sg "ECS tasks - traffic from ALB and other services"
sg SG_DB  habitloop-db-sg  "RDS - Postgres from ECS tasks only"

CF_PL=$(aws ec2 describe-managed-prefix-lists --filters Name=prefix-list-name,Values=com.amazonaws.global.cloudfront.origin-facing \
  --query 'PrefixLists[0].PrefixListId' --output text)

allow "$SG_ALB" "IpProtocol=tcp,FromPort=80,ToPort=80,PrefixListIds=[{PrefixListId=$CF_PL,Description=CloudFront}]"
allow "$SG_APP" "IpProtocol=tcp,FromPort=8081,ToPort=8086,UserIdGroupPairs=[{GroupId=$SG_ALB,Description=ALB}]"
allow "$SG_APP" "IpProtocol=tcp,FromPort=8081,ToPort=8086,UserIdGroupPairs=[{GroupId=$SG_APP,Description=service-to-service}]"
allow "$SG_DB"  "IpProtocol=tcp,FromPort=5432,ToPort=5432,UserIdGroupPairs=[{GroupId=$SG_APP,Description=ECS tasks}]"
aws ec2 revoke-security-group-egress --group-id "$SG_DB" --ip-permissions 'IpProtocol=-1,IpRanges=[{CidrIp=0.0.0.0/0}]' >/dev/null 2>&1 || true

if [[ -z "${NACL_DATA:-}" ]]; then
  log "network ACL for data subnets"
  save NACL_DATA "$(aws ec2 create-network-acl --vpc-id "$VPC_ID" --tag-specifications "$(tags network-acl habitloop-data-nacl)" --query NetworkAcl.NetworkAclId --output text)"
  n=100
  for cidr in 10.0.10.0/24 10.0.11.0/24; do
    aws ec2 create-network-acl-entry --network-acl-id "$NACL_DATA" --ingress --rule-number $n --protocol tcp --port-range From=5432,To=5432 --cidr-block $cidr --rule-action allow
    aws ec2 create-network-acl-entry --network-acl-id "$NACL_DATA" --egress --rule-number $n --protocol tcp --port-range From=1024,To=65535 --cidr-block $cidr --rule-action allow
    n=$((n+10))
  done
  for s in "$DATA_A" "$DATA_B"; do
    assoc=$(aws ec2 describe-network-acls --filters Name=association.subnet-id,Values="$s" \
      --query "NetworkAcls[0].Associations[?SubnetId=='$s'].NetworkAclAssociationId" --output text)
    aws ec2 replace-network-acl-association --association-id "$assoc" --network-acl-id "$NACL_DATA" >/dev/null
  done
fi

log "security ready"

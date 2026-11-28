#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"

AZ1=${AWS_REGION}a
AZ2=${AWS_REGION}b

if [[ -z "${VPC_ID:-}" ]]; then
  log "VPC 10.0.0.0/16"
  save VPC_ID "$(aws ec2 create-vpc --cidr-block 10.0.0.0/16 --tag-specifications "$(tags vpc habitloop-vpc)" --query Vpc.VpcId --output text)"
  aws ec2 modify-vpc-attribute --vpc-id "$VPC_ID" --enable-dns-hostnames
fi

subnet() {
  local key=$1 cidr=$2 az=$3 name=$4
  if [[ -z "${!key:-}" ]]; then
    log "subnet $name $cidr ($az)"
    save "$key" "$(aws ec2 create-subnet --vpc-id "$VPC_ID" --cidr-block "$cidr" --availability-zone "$az" \
      --tag-specifications "$(tags subnet "$name")" --query Subnet.SubnetId --output text)"
  fi
}
subnet PUB_A  10.0.0.0/24  "$AZ1" habitloop-public-a
subnet PUB_B  10.0.1.0/24  "$AZ2" habitloop-public-b
subnet APP_A  10.0.10.0/24 "$AZ1" habitloop-app-a
subnet APP_B  10.0.11.0/24 "$AZ2" habitloop-app-b
subnet DATA_A 10.0.20.0/24 "$AZ1" habitloop-data-a
subnet DATA_B 10.0.21.0/24 "$AZ2" habitloop-data-b

if [[ -z "${IGW_ID:-}" ]]; then
  log "internet gateway"
  save IGW_ID "$(aws ec2 create-internet-gateway --tag-specifications "$(tags internet-gateway habitloop-igw)" --query InternetGateway.InternetGatewayId --output text)"
  aws ec2 attach-internet-gateway --internet-gateway-id "$IGW_ID" --vpc-id "$VPC_ID"
fi

route_table() {
  local key=$1 name=$2; shift 2
  if [[ -z "${!key:-}" ]]; then
    log "route table $name"
    save "$key" "$(aws ec2 create-route-table --vpc-id "$VPC_ID" --tag-specifications "$(tags route-table "$name")" --query RouteTable.RouteTableId --output text)"
    for s in "$@"; do aws ec2 associate-route-table --route-table-id "${!key}" --subnet-id "${!s}" >/dev/null; done
  fi
}
route_table RT_PUBLIC habitloop-public-rt PUB_A PUB_B
route_table RT_APP habitloop-app-rt APP_A APP_B
route_table RT_DATA habitloop-data-rt DATA_A DATA_B

aws ec2 create-route --route-table-id "$RT_PUBLIC" --destination-cidr-block 0.0.0.0/0 --gateway-id "$IGW_ID" >/dev/null 2>&1 || true

if [[ -z "${NAT_ID:-}" ]]; then
  log "NAT gateway (single, in public-a)"
  save EIP_ALLOC "$(aws ec2 allocate-address --domain vpc --tag-specifications "$(tags elastic-ip habitloop-nat-eip)" --query AllocationId --output text)"
  save NAT_ID "$(aws ec2 create-nat-gateway --subnet-id "$PUB_A" --allocation-id "$EIP_ALLOC" \
    --tag-specifications "$(tags natgateway habitloop-nat)" --query NatGateway.NatGatewayId --output text)"
  aws ec2 wait nat-gateway-available --nat-gateway-ids "$NAT_ID"
fi
aws ec2 create-route --route-table-id "$RT_APP" --destination-cidr-block 0.0.0.0/0 --nat-gateway-id "$NAT_ID" >/dev/null 2>&1 || true

endpoint() {
  local key=$1 svc=$2
  if [[ -z "${!key:-}" ]]; then
    log "gateway endpoint $svc"
    save "$key" "$(aws ec2 create-vpc-endpoint --vpc-id "$VPC_ID" --vpc-endpoint-type Gateway \
      --service-name "com.amazonaws.$AWS_REGION.$svc" --route-table-ids "$RT_APP" \
      --tag-specifications "$(tags vpc-endpoint "habitloop-$svc-endpoint")" --query VpcEndpoint.VpcEndpointId --output text)"
  fi
}
endpoint VPCE_S3 s3
endpoint VPCE_DDB dynamodb

log "network ready: $VPC_ID"

#!/usr/bin/env bash
source "$(dirname "$0")/config.sh"
BUCKET=${BUCKET:-$APP-web-$ACCOUNT}
CACHING_OPTIMIZED=658327ea-f89d-4fab-a63d-7e88639e58f6
CACHING_DISABLED=4135ea2d-6df8-44a3-9df3-4b5a84be39ad
ALL_VIEWER_EXCEPT_HOST=b689b0a8-53d0-40ab-baf2-68738e2966ac
SECURITY_HEADERS=67f7725c-6f97-4210-82d7-5512b31e9d03
DIR=$(dirname "$0")/cloudfront

log "private S3 bucket $BUCKET"
aws s3api head-bucket --bucket "$BUCKET" >/dev/null 2>&1 || \
  aws s3api create-bucket --bucket "$BUCKET" --create-bucket-configuration LocationConstraint=$AWS_REGION >/dev/null
aws s3api delete-bucket-website --bucket "$BUCKET"
aws s3api put-public-access-block --bucket "$BUCKET" --public-access-block-configuration \
  BlockPublicAcls=true,IgnorePublicAcls=true,BlockPublicPolicy=true,RestrictPublicBuckets=true
aws s3api put-bucket-encryption --bucket "$BUCKET" --server-side-encryption-configuration \
  '{"Rules":[{"ApplyServerSideEncryptionByDefault":{"SSEAlgorithm":"AES256"}}]}'
aws s3api put-bucket-tagging --bucket "$BUCKET" --tagging "TagSet=[{Key=Project,Value=$APP}]"
save BUCKET "$BUCKET"

if [[ -z "${OAC_ID:-}" ]]; then
  log "Origin Access Control"
  save OAC_ID "$(aws cloudfront create-origin-access-control --origin-access-control-config \
    Name=$APP-oac,SigningProtocol=sigv4,SigningBehavior=always,OriginAccessControlOriginType=s3 \
    --query OriginAccessControl.Id --output text)"
fi

if [[ -z "${CF_FUNCTION_ARN:-}" ]]; then
  log "CloudFront Function spa-rewrite"
  etag=$(aws cloudfront create-function --name $APP-spa-rewrite --function-code "fileb://$DIR/spa-rewrite.js" \
    --function-config Comment="SPA deep links",Runtime=cloudfront-js-2.0 --query ETag --output text)
  aws cloudfront publish-function --name $APP-spa-rewrite --if-match "$etag" >/dev/null
  save CF_FUNCTION_ARN "$(aws cloudfront describe-function --name $APP-spa-rewrite --stage LIVE --query FunctionSummary.FunctionMetadata.FunctionARN --output text)"
fi

if [[ -z "${CF_ID:-}" ]]; then
  log "CloudFront distribution (S3 + /api/* -> ALB)"
  ORIGIN_SECRET=$(aws secretsmanager get-secret-value --secret-id habitloop/origin-verify --query SecretString --output text)
  cat > /tmp/hl-cf.json <<JSON
{
  "CallerReference": "$APP-$(date +%s)",
  "Comment": "HabitLoop web + API",
  "Enabled": true,
  "HttpVersion": "http2and3",
  "PriceClass": "PriceClass_200",
  "DefaultRootObject": "index.html",
  "Origins": {"Quantity": 2, "Items": [
    {"Id": "s3-web", "DomainName": "$BUCKET.s3.$AWS_REGION.amazonaws.com", "OriginAccessControlId": "$OAC_ID",
     "S3OriginConfig": {"OriginAccessIdentity": ""}},
    {"Id": "alb-api", "DomainName": "$ALB_DNS",
     "CustomHeaders": {"Quantity": 1, "Items": [{"HeaderName": "X-Origin-Verify", "HeaderValue": "$ORIGIN_SECRET"}]},
     "CustomOriginConfig": {"HTTPPort": 80, "HTTPSPort": 443, "OriginProtocolPolicy": "http-only",
       "OriginReadTimeout": 30, "OriginKeepaliveTimeout": 5, "OriginSslProtocols": {"Quantity": 1, "Items": ["TLSv1.2"]}}}
  ]},
  "DefaultCacheBehavior": {
    "TargetOriginId": "s3-web", "ViewerProtocolPolicy": "redirect-to-https", "Compress": true,
    "CachePolicyId": "$CACHING_OPTIMIZED", "ResponseHeadersPolicyId": "$SECURITY_HEADERS",
    "AllowedMethods": {"Quantity": 2, "Items": ["GET", "HEAD"], "CachedMethods": {"Quantity": 2, "Items": ["GET", "HEAD"]}},
    "FunctionAssociations": {"Quantity": 1, "Items": [{"FunctionARN": "$CF_FUNCTION_ARN", "EventType": "viewer-request"}]}
  },
  "CacheBehaviors": {"Quantity": 1, "Items": [{
    "PathPattern": "/api/*", "TargetOriginId": "alb-api", "ViewerProtocolPolicy": "https-only", "Compress": true,
    "CachePolicyId": "$CACHING_DISABLED", "OriginRequestPolicyId": "$ALL_VIEWER_EXCEPT_HOST",
    "ResponseHeadersPolicyId": "$SECURITY_HEADERS",
    "AllowedMethods": {"Quantity": 7, "Items": ["GET","HEAD","OPTIONS","PUT","POST","PATCH","DELETE"],
      "CachedMethods": {"Quantity": 2, "Items": ["GET", "HEAD"]}}
  }]},
  "ViewerCertificate": {"CloudFrontDefaultCertificate": true, "MinimumProtocolVersion": "TLSv1.2_2021"}
}
JSON
  id=$(aws cloudfront create-distribution --distribution-config file:///tmp/hl-cf.json --query Distribution.Id --output text)
  save CF_ID "$id"
fi
save CF_DOMAIN "$(aws cloudfront get-distribution --id "$CF_ID" --query Distribution.DomainName --output text)"

aws s3api put-bucket-policy --bucket "$BUCKET" --policy "{
  \"Version\":\"2012-10-17\",\"Statement\":[{\"Sid\":\"CloudFrontOnly\",\"Effect\":\"Allow\",
  \"Principal\":{\"Service\":\"cloudfront.amazonaws.com\"},\"Action\":\"s3:GetObject\",\"Resource\":\"arn:aws:s3:::$BUCKET/*\",
  \"Condition\":{\"StringEquals\":{\"AWS:SourceArn\":\"arn:aws:cloudfront::$ACCOUNT:distribution/$CF_ID\"}}}]}"

if [[ "${SKIP_BUILD:-}" != 1 ]]; then
  log "build SvelteKit app"
  (cd "$ROOT/frontend" && npm run build >/dev/null)
fi
BUILD=$ROOT/frontend/app/build
log "upload to s3://$BUCKET"
aws s3 sync "$BUILD/_app/immutable" "s3://$BUCKET/_app/immutable" --delete --only-show-errors \
  --cache-control "public,max-age=31536000,immutable"
aws s3 sync "$BUILD" "s3://$BUCKET" --delete --only-show-errors --exclude "_app/immutable/*" --exclude "docs/*" \
  --cache-control "no-cache"
aws s3 cp "$DIR/docs-index.html" "s3://$BUCKET/docs/index.html" --cache-control no-cache --only-show-errors
aws s3 sync "$ROOT/docs/api" "s3://$BUCKET/docs/specs" --exclude "*" --include "*.openapi.json" \
  --cache-control no-cache --only-show-errors
aws cloudfront create-invalidation --distribution-id "$CF_ID" --paths "/*" >/dev/null
log "frontend live at https://$CF_DOMAIN"

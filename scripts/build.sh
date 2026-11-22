#!/usr/bin/env bash
# Builds all service JARs (tests included) and the Lambda zip used by docker compose / AWS.
set -euo pipefail
cd "$(dirname "$0")/.."
./lambdas/event-normalizer/build.sh
mvn -B package "$@"
echo "Build done. Next: docker compose up -d --build"

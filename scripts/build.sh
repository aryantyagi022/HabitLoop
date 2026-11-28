#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
./lambdas/event-normalizer/build.sh
mvn -B package "$@"
echo "Build done. Next: docker compose up -d --build"

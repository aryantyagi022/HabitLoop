#!/usr/bin/env bash
# Packages the Lambda (no third-party deps: boto3 is provided by the python3.12 runtime).
set -euo pipefail
cd "$(dirname "$0")"
rm -rf dist && mkdir -p dist
zip -q -j dist/event-normalizer.zip handler.py normalizer.py
echo "Built $(pwd)/dist/event-normalizer.zip"

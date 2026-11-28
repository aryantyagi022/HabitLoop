#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
rm -rf dist && mkdir -p dist
zip -q -j dist/event-normalizer.zip handler.py normalizer.py
echo "Built $(pwd)/dist/event-normalizer.zip"

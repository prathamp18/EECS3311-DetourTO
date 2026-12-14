#!/usr/bin/env bash
# Builds DetourTO and copies the JAR and the sample data into kuma/ for the Docker image.
# Run from anywhere:  bash kuma/prepare.sh
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -q package
cp target/detourto.jar kuma/my-agent.jar
rm -rf kuma/data kuma/scenarios
mkdir -p kuma/data kuma/results
cp -R data/sample kuma/data/sample
cp -R scenarios kuma/scenarios
echo "Ready: kuma/my-agent.jar, kuma/data/sample, kuma/scenarios"

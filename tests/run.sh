#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
src=app/src/main/java/org/blackbike/lab
mkdir -p build
kotlinc "$src"/{Engine,Journal,RequestGate,Session,Routes,Elevation,Continuity}.kt tests/*.kt -include-runtime -d build/blackbike-tests.jar
for name in SessionTest Fallback GateTest JournalTest Replay RouteTest HeightTest ContinuityTest; do
    java -cp build/blackbike-tests.jar "org.blackbike.lab.${name}Kt"
done

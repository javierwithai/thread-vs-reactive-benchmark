#!/bin/sh
# Runs a benchmark from a configuration file without the UI.  Usage: ./run-bench.sh configs/smoke.json
cd "$(dirname "$0")" || exit 1
[ -n "$1" ] || { echo "Usage: $0 <config.json>"; exit 1; }
exec java --enable-native-access=ALL-UNNAMED -cp "ui/target/ui-1.0-SNAPSHOT.jar:ui/target/lib/*" org.example.bench.runner.RunnerMain "$@"

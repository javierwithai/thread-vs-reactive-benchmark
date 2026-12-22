#!/bin/sh
# Starts the monitor server (verification proxy: generator -> monitor -> tested server). Build first with ./build.sh.
# Usage: ./run-monitor.sh --listen 18100 [--target 18002]
cd "$(dirname "$0")" || exit 1
exec java -Xmx512m -cp "monitor/target/monitor-1.0-SNAPSHOT.jar" org.example.bench.monitor.MonitorMain "$@"

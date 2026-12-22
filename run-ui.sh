#!/bin/sh
# Starts the Swing UI (build first with ./build.sh).
cd "$(dirname "$0")" || exit 1
exec java --enable-native-access=ALL-UNNAMED -cp "ui/target/ui-1.0-SNAPSHOT.jar:ui/target/lib/*" org.example.bench.ui.BenchApp

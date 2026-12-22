#!/bin/sh
# Builds everything and runs the fast tests.  Usage: ./build.sh
cd "$(dirname "$0")" || exit 1
. ./mvn-path.sh
mvn -q install "$@"

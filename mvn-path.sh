# Sourced by the other scripts: puts a Maven on the PATH if there is none (uses the newest one cached in ~/.m2/wrapper).
if ! command -v mvn >/dev/null 2>&1; then
  CACHED=$(ls -d "$HOME"/.m2/wrapper/dists/apache-maven-*/*/bin 2>/dev/null | sort | tail -1)
  if [ -n "$CACHED" ]; then export PATH="$CACHED:$PATH"; else echo "Maven not found" >&2; exit 1; fi
fi

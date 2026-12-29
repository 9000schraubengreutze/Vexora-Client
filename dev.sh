#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"

JDK=""

for dir in _local_and_tools/.tools/jdk-25* .tools/jdk-25*; do
	if [ -x "$dir/bin/java" ] || [ -x "$dir/bin/java.exe" ]; then
		JDK="$PWD/$dir"
		break
	fi
done

if [ -z "$JDK" ] && [ -n "${JAVA_HOME:-}" ]; then
	if [ -x "$JAVA_HOME/bin/java" ] || [ -x "$JAVA_HOME/bin/java.exe" ]; then
		JDK="$JAVA_HOME"
	fi
fi

if [ -z "$JDK" ]; then
	echo "Java 25 was not found. Put a JDK 25 folder at _local_and_tools/.tools/jdk-25, or set JAVA_HOME to your JDK 25 folder." >&2
	exit 1
fi

export JAVA_HOME="$JDK"
export PATH="$JAVA_HOME/bin:$PATH"

exec ./gradlew "$@"

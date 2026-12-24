#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p bin
find src -name '*.java' -print > sources.txt
javac -encoding UTF-8 -d bin @sources.txt
rm -f sources.txt
exec java -cp bin Main

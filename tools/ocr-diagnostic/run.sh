#!/usr/bin/env bash
set -euo pipefail
root=$(CDPATH= cd -- "$(dirname "$0")/../.." && pwd)
cd "$root"
./mvnw -q -pl modules/vision -am compile -DskipTests
mkdir -p tools/ocr-diagnostic/target/classes
./mvnw -q -f tools/ocr-diagnostic/pom.xml dependency:build-classpath \
  -Dmdep.outputFile=target/classpath.txt
dependencies=$(cat tools/ocr-diagnostic/target/classpath.txt)
classpath="modules/api/target/classes:modules/vision/target/classes:$dependencies"
javac --release 21 -cp "$classpath" -d tools/ocr-diagnostic/target/classes tools/ocr-diagnostic/src/OcrDiagnostic.java
exec java -cp "tools/ocr-diagnostic/target/classes:$classpath" OcrDiagnostic "$@"

#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
: "${ORT_JAR:?Set ORT_JAR to the onnxruntime 1.20.0 desktop jar}"
src=app/src/main/java/eu/kanade/tachiyomi/ui/reader/translation
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
python3 scripts/fetch_studio_balloon_model.py
python3 qa/vnext_fixtures/shape_probe.py "$tmp/pages"
# Use the actual rectangle declarations without pulling in the Android page lifecycle.
sed -n '1p; /^data class NormalizedBubbleRect/p; /^fun normalizedBubbleRect(/,/^}/p' "$src/ReaderV7Policy.kt" >"$tmp/Geometry.kt"
sources=("$tmp/Geometry.kt" "$src/Interior.kt" "$src/StudioBalloonModel.kt" qa/vnext_fixtures/BalloonProbe.kt)
if [[ -n "${KOTLIN_LIB:-}" ]]; then
    stdlib=$(find "$KOTLIN_LIB" -maxdepth 1 -name 'kotlin-stdlib-[0-9]*.jar' -print -quit)
    java -cp "$KOTLIN_LIB/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
        -classpath "$ORT_JAR:$stdlib" -d "$tmp/probe.jar" "${sources[@]}"
else
    stdlib=
    kotlinc -classpath "$ORT_JAR" -include-runtime -d "$tmp/probe.jar" "${sources[@]}"
fi
java -Xmx512m -cp "$tmp/probe.jar:$ORT_JAR:$stdlib" eu.kanade.tachiyomi.ui.reader.translation.BalloonProbeKt "$tmp/pages"

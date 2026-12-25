#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -encoding UTF-8 -d "$tmp" app/src/main/java/com/tk/dosyoneticisi/FileEngine.java tests/FileEngineTest.java app/src/main/java/com/tk/dosyoneticisi/ProtectedCommands.java tests/ProtectedCommandsTest.java app/src/main/java/com/tk/dosyoneticisi/TextureInpaint.java tests/TextureInpaintTest.java app/src/main/java/com/tk/dosyoneticisi/LocalFtpServer.java tests/LocalFtpServerTest.java app/src/main/java/com/tk/dosyoneticisi/SelectionMask.java tests/SelectionMaskTest.java
java -cp "$tmp" FileEngineTest
java -cp "$tmp" ProtectedCommandsTest
java -cp "$tmp" TextureInpaintTest
java -cp "$tmp" LocalFtpServerTest
java -cp "$tmp" SelectionMaskTest

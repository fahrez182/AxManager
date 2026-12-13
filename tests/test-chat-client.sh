#!/usr/bin/env bash
# Run the assistant protocol fixtures on a JDK 21 host.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT

dependency() {
    local name=$1 path=$2 digest=$3
    curl -fLsS --max-time 60 "https://repo.maven.apache.org/maven2/$path" -o "$scratch/$name"
    printf '%s  %s\n' "$digest" "$scratch/$name" | sha256sum -c -
}

dependency gson.jar com/google/code/gson/gson/2.14.0/gson-2.14.0.jar 2cbd119bf1961c28788310963dc80ba65f58cdeec1dd139c8bdb1240faa2c36f
dependency junit.jar junit/junit/4.13.2/junit-4.13.2.jar 8e495b634469d64fb8acfa3495a065cbacc8a0fff55ce1e31007be4c16dc57d3
dependency hamcrest.jar org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar 66fdef91e9739348df7a096aa384a5685f4e875584cce89386a7a47251c4d8e9
classpath="$scratch:$scratch/gson.jar:$scratch/junit.jar:$scratch/hamcrest.jar"
assistant=manager/src/main/java/frb/axeron/manager/ai
javac --add-modules jdk.httpserver -cp "$classpath" -d "$scratch" \
    "$assistant/ChatClient.java" "$assistant/ChatImage.java" "$assistant/ChatTextFile.java" tests/ChatClientTest.java tests/ChatImageTest.java
java --add-modules jdk.httpserver -Djava.awt.headless=true -cp "$classpath" \
    org.junit.runner.JUnitCore frb.axeron.manager.ai.ChatImageTest
keytool -genkeypair -alias localhost -keyalg RSA -keysize 2048 -dname CN=localhost \
    -ext SAN=IP:127.0.0.1 -validity 2 -storetype PKCS12 -keystore "$scratch/test.p12" \
    -storepass changeit -keypass changeit
java --add-modules jdk.httpserver -cp "$classpath" ChatClientTest "$scratch/test.p12"

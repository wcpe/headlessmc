#!/usr/bin/env bash
# Run without a tag for a local preview or a pull request.
set -euo pipefail
cd "$(dirname "$0")/.."

base=$(sed -n 's/^version=//p' gradle.properties)
[[ $base =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[a-zA-Z0-9.-]+)?$ ]] || {
    echo 'Invalid version in gradle.properties' >&2
    exit 1
}
revision=preview
if (( $# )); then
    prefix="wcpe-v$base."
    revision=${1#"$prefix"}
    if [[ $# != 1 || $1 != "$prefix"* || ! $revision =~ ^[1-9][0-9]*$ ]]; then
        echo "Expected a tag such as ${prefix}1 matching gradle.properties" >&2
        exit 1
    fi
fi
version="$base-wcpe.$revision"

"${GRADLE_BIN:-./gradlew}" --console=plain --max-workers=4 \
    -PuberJar -PapplicationVersion="$version" \
    :headlessmc-platform:test \
    :headlessmc-platform:headlessmc-platform-all:test \
    :headlessmc-platform:headlessmc-platform-util:test \
    :headlessmc-platform:headlessmc-platform-vanilla:test \
    :headlessmc-platform:headlessmc-platform-fabric:test \
    :headlessmc-platform:headlessmc-platform-forge:test \
    :headlessmc-platform:headlessmc-platform-neoforge:test \
    :headlessmc-files:headlessmc-files-cache:test \
    :headlessmc-commands:headlessmc-commands-version:test \
    :headlessmc-application:quarkusBuild

out=build/wcpe-release
mkdir -p "$out"
cp "headlessmc-application/build/headlessmc-application-$base-runner.jar" "$out/headlessmc.jar"
cp LICENSE "$out/LICENSE"
cd "$out"
unzip -p headlessmc.jar META-INF/LICENSE-headlessmc | cmp - LICENSE
home=$(mktemp -d)
trap 'rm -rf "$home"' EXIT
launcher=(java "-Dhmc.files.location=$home" "-Dhmc.files.mc=$home/minecraft"
    -Dhmc.jline.enabled=false -Dhmc.updater.enabled=false -Dhmc.java.check-for-updates=false
    -jar headlessmc.jar)
"${launcher[@]}" --version | grep -Fx "HeadlessMc $version"
"${launcher[@]}" version refresh --help | grep -F 'headlessmc version refresh'
sha256sum headlessmc.jar | tee headlessmc.jar.sha256

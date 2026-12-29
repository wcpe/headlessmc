# HeadlessMC releases for Calcite

The [HeadlessMC for Calcite workflow](../.github/workflows/wcpe-release.yml) tests and builds a
standalone Java 25 launcher in the [wcpe fork](https://github.com/wcpe/headlessmc).
Pull requests build a preview. Only a new `wcpe-v<base>.<revision>` tag can publish a release.
The base must match `version` in `gradle.properties`, and the revision starts at 1.
For example, `wcpe-v3.0.0-RC9.1` produces a launcher reporting `3.0.0-RC9-wcpe.1`.
Versions with a pre-release suffix such as `-RC9` are marked as pre-releases on GitHub.

## Build locally

On Linux with JDK 25, Bash, unzip and GNU coreutils, run:

```sh
scripts/build-wcpe-release.sh
cd build/wcpe-release
sha256sum -c headlessmc.jar.sha256
java -jar headlessmc.jar --version
```

The script runs the platform, version command and file cache tests. It checks the embedded
license, launcher version and `version refresh` command before generating the checksum.
Passing a tag to the script builds that version locally without publishing it.

## Publish and update Calcite

1. Choose a reviewed commit and a new revision. For example, to publish the current commit
   when the base is `3.0.0-RC9` and revision 1 is unused, run
   `git push origin HEAD:refs/tags/wcpe-v3.0.0-RC9.1`. Never move a published tag.
2. Check the run and the [release](https://github.com/wcpe/headlessmc/releases).
   A separate job verifies the tag and the build checksum and uploads `headlessmc.jar`,
   `headlessmc.jar.sha256` and `LICENSE`.
3. Download the JAR and checksum from that release and run `sha256sum -c headlessmc.jar.sha256`.
   Check the release commit and the asset digest on GitHub. Update `HMC_VERSION` and
   `HMC_SHA256` together in Calcite's `src/hmc.ts` using the **published** JAR.
   Calcite pins the digest in its source so a subsequent change to the release or mirror
   cannot silently change the executable.

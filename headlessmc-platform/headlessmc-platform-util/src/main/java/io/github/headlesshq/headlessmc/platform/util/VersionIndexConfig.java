package io.github.headlesshq.headlessmc.platform.util;

import io.github.headlesshq.headlessmc.config.DynamicConfig;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.time.Duration;
import java.util.Optional;

/** Settings for public version indexes only. Profiles and installed-version matches stay private. */
@ConfigMapping(prefix = "hmc.version-index")
public interface VersionIndexConfig extends DynamicConfig {
    Optional<String> directory();

    /** Set to zero to refresh on the next lookup, even if a valid file exists. */
    @WithDefault("P180D")
    Duration maxAge();

    /** Maximum time for an index refresh including retries and response body reads. */
    @WithDefault("PT30S")
    Duration timeout();
}

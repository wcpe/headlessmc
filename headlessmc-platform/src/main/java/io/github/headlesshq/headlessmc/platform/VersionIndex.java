package io.github.headlesshq.headlessmc.platform;

import io.github.headlesshq.headlessmc.files.cache.Cache;

/** A public platform index shared by version lookups and explicit refreshes. */
public interface VersionIndex<V> {
    String name();

    Cache<V> cache();

    /** Bypass the age check and report which data is actually available afterwards. */
    Status refresh();

    enum Status {
        UPDATED, CACHED, BUNDLED
    }
}

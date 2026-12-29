package io.github.headlesshq.headlessmc.platform.util;

import io.github.headlesshq.headlessmc.files.AppFiles;
import io.github.headlesshq.headlessmc.files.FileService;
import io.github.headlesshq.headlessmc.files.cache.*;
import io.github.headlesshq.headlessmc.net.DownloadRetry;
import io.github.headlesshq.headlessmc.net.DownloadService;
import io.github.headlesshq.headlessmc.platform.VersionIndex;
import io.github.headlesshq.headlessmc.reflection.ReflectionRegistered;
import io.github.headlesshq.headlessmc.util.json.JsonService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.util.TypeLiteral;
import jakarta.inject.Inject;
import lombok.RequiredArgsConstructor;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

@ApplicationScoped
@RequiredArgsConstructor(onConstructor_ = {@Inject})
public class PlatformCacheServiceImpl implements PlatformCacheService {
    private final DownloadService downloadService;
    private final FileService fileService;
    private final AppFiles files;
    private final JsonService jsonService;
    private final VersionIndexConfig config;

    //@Produces
    //@ApplicationScoped
    //public <J> Cache<J> createCache(InjectionPoint point) {
    // if we implemented PlatformID we could actually do this and e.g.
    // inject @Vanilla Cache<VanillaManifest>
    // by getting @Vanilla from the point and looking up a list of PlatformIDs
    // for the one that has the Vanilla.Literal
    //}

    @Override
    public <J extends ReflectionRegistered> Cache<J> versionCache(TypeLiteral<J> type, String platformName, URI url) {
        return versionCache(type, platformName, url, 0);
    }

    @Override
    public <J extends ReflectionRegistered> Cache<J> versionCache(
        TypeLiteral<J> type,
        String platformName,
        URI url,
        long version
    ) {
        return versionIndex(type, platformName, url, version, value -> true).cache();
    }

    @Override
    public <J extends ReflectionRegistered> Cache<List<J>> versionCacheList(
        TypeLiteral<List<J>> type,
        String platformName,
        URI url,
        long version
    ) {
        return versionIndex(type, platformName, url, version, value -> true).cache();
    }

    @Override
    public <J> VersionIndex<J> versionIndex(
        TypeLiteral<J> type,
        String platformName,
        URI url,
        long version,
        Predicate<J> valid
    ) {
        String name = platformName + "-versions.json";
        Path directory = config.directory().map(fileService::getUserPath).orElseGet(files::getCacheDir);
        JsonResource<J> bundled = new JsonResource<>(
            CacheExceptionHandler.logging(), jsonService, type, JsonResource.getDefaultClassLoader(),
            platformName + "/" + name, version
        );
        VersionIndexSource.Remote<J> remote = cached -> {
            var builder = downloadService.download(url);
            // A cold Fabric lookup may require a retry. With a usable file, fall back on the first error.
            var request = cached ? builder.retry(DownloadRetry.none()) : builder.retry(3, 1000, 2.0, 0.5);
            return Optional.ofNullable(request.jsonRegisteredForReflection(type));
        };
        VersionIndexSource<J> source = new VersionIndexSource<>(
            jsonService, type, version, fileService.getPath(directory, name), config.maxAge(),
            config.timeout(), remote, bundled, valid
        );
        Cache<J> cache = CacheBuilder.<J>create()
            .withVersion(version)
            .withSource(bundled)
            .withSource(source)
            .build();
        return new Index<>(platformName, cache, source);
    }

    private record Index<V>(String name, Cache<V> cache, VersionIndexSource<V> source) implements VersionIndex<V> {
        @Override
        public Status refresh() {
            var result = source.load(true);
            cache.set(result.value());
            return result.status();
        }
    }

}

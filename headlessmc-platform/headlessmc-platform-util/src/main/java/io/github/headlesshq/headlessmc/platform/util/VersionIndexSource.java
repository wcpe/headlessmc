package io.github.headlesshq.headlessmc.platform.util;

import io.github.headlesshq.headlessmc.exceptions.HeadlessMcException;
import io.github.headlesshq.headlessmc.exceptions.UncheckedInterruptedException;
import io.github.headlesshq.headlessmc.files.cache.*;
import io.github.headlesshq.headlessmc.platform.VersionIndex.Status;
import io.github.headlesshq.headlessmc.util.json.JsonParseException;
import io.github.headlesshq.headlessmc.util.json.JsonService;
import jakarta.enterprise.util.TypeLiteral;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/**
 * The authoritative tier for a version index. TieredCache.get() starts at the last
 * source, so a file in an earlier tier alone cannot prevent a network request.
 * Only a successful download may change the file or its freshness.
 */
@Slf4j
record VersionIndexSource<V>(
    JsonService json,
    TypeLiteral<V> type,
    long version,
    Path path,
    Duration maxAge,
    Duration timeout,
    Remote<V> remote,
    CacheSource<V> bundled,
    Predicate<V> valid
) implements CacheSource<V> {
    @FunctionalInterface
    interface Remote<V> {
        Optional<V> get(boolean cached);
    }

    record Result<V>(V value, Status status) {}

    @Override
    public Optional<V> get() {
        return Optional.of(load(false).value());
    }

    Result<V> load(boolean force) {
        Optional<V> local = new JsonCacheFile<>(
            CacheExceptionHandler.logging(), json, type, version, path
        ).get().filter(valid);
        if (!force && local.isPresent() && fresh()) {
            log.debug("Using cached version index {}", path);
            return new Result<>(local.get(), Status.CACHED);
        }

        try {
            V downloaded = download(local.isPresent()).filter(valid)
                .orElseThrow(() -> new CacheException("Invalid or empty version index"));
            store(downloaded);
            return new Result<>(downloaded, Status.UPDATED);
        } catch (HeadlessMcException e) {
            V fallback = local.or(bundled::get).orElseThrow(() -> e);
            log.warn("Could not refresh {}, using {} index: {}", path,
                local.isPresent() ? "cached" : "bundled", e.getMessage());
            return new Result<>(fallback, local.isPresent() ? Status.CACHED : Status.BUNDLED);
        }
    }

    // An HTTP connection timeout alone does not bound a stalled response body.
    // Only the calling thread may publish a result, so a late response cannot overwrite a newer file.
    private Optional<V> download(boolean cached) {
        FutureTask<Optional<V>> task = new FutureTask<>(() -> remote.get(cached));
        Thread.startVirtualThread(task);
        try {
            return task.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new CacheException("Index refresh timed out after " + timeout, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UncheckedInterruptedException(e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            if (e.getCause() instanceof Error error) {
                throw error;
            }

            throw new CacheException(e.getCause());
        } finally {
            task.cancel(true);
        }
    }

    private boolean fresh() {
        if (!maxAge.isPositive()) {
            return false;
        }

        try {
            Duration age = Duration.between(Files.getLastModifiedTime(path).toInstant(), Instant.now());
            return !age.isNegative() && age.compareTo(maxAge) < 0;
        } catch (IOException e) {
            log.debug("Could not determine age of {}", path, e);
            return false;
        }
    }

    private void store(V value) {
        try {
            Path directory = path.toAbsolutePath().getParent();
            Files.createDirectories(directory);
            Path tmp = Files.createTempFile(directory, path.getFileName().toString(), ".tmp");
            try {
                json.write(tmp, new CacheObject<>(version, value), false);
                // If the file system cannot replace atomically, keep the previous index intact.
                Files.move(tmp, path, ATOMIC_MOVE, REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | JsonParseException e) {
            throw new CacheException("Could not cache version index " + path, e);
        }
    }
}

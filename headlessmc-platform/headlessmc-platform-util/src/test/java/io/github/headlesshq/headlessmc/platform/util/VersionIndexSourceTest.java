package io.github.headlesshq.headlessmc.platform.util;

import io.github.headlesshq.headlessmc.exceptions.UncheckedInterruptedException;
import io.github.headlesshq.headlessmc.files.cache.*;
import io.github.headlesshq.headlessmc.platform.VersionIndex.Status;
import io.github.headlesshq.headlessmc.util.json.jackson.DefaultJacksonJsonService;
import jakarta.enterprise.util.TypeLiteral;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class VersionIndexSourceTest {
    private final DefaultJacksonJsonService json = new DefaultJacksonJsonService();
    private final TypeLiteral<List<String>> type = new TypeLiteral<>() {};
    private final AtomicInteger downloads = new AtomicInteger();

    @TempDir
    Path dir;

    private Path path() {
        return dir.resolve("shared/versions.json");
    }

    private Cache<List<String>> cache(Duration maxAge, CacheSource<List<String>> remote) {
        CacheSource<List<String>> bundled = () -> Optional.of(List.of("bundled"));
        return CacheBuilder.<List<String>>create()
            .withVersion(1)
            .withSource(bundled)
            .withSource(new VersionIndexSource<>(
                json, type, 1, path(), maxAge, Duration.ofSeconds(5), cached -> remote.get(), bundled,
                value -> !value.isEmpty()
            ))
            .build();
    }

    private Cache<List<String>> online() {
        return cache(Duration.ofDays(1), () -> Optional.of(List.of("remote-" + downloads.incrementAndGet())));
    }

    private Cache<List<String>> offline() {
        return cache(Duration.ofDays(1), () -> { throw new CacheException("offline"); });
    }

    @Test
    void newInstancesReuseDiskAndReadsDoNotExtendExpiry() throws IOException {
        assertEquals(List.of("remote-1"), online().get().orElseThrow());
        Files.setLastModifiedTime(path(), FileTime.from(Instant.now().minusSeconds(3600)));
        FileTime modified = Files.getLastModifiedTime(path());
        assertEquals(List.of("remote-1"), online().get().orElseThrow());
        assertEquals(List.of("remote-1"), cache(Duration.ofDays(1), () -> fail("unexpected request"))
            .view((index, previous) -> index).get().orElseThrow());
        assertEquals(modified, Files.getLastModifiedTime(path()));
        assertEquals(1, downloads.get());
    }

    @Test
    void staleIndexSurvivesFailureAndIsReplacedAfterSuccess() throws IOException {
        online().get();
        Files.setLastModifiedTime(path(), FileTime.from(Instant.EPOCH));
        assertEquals(List.of("remote-1"), offline().get().orElseThrow());
        assertEquals(Instant.EPOCH, Files.getLastModifiedTime(path()).toInstant());
        assertEquals(List.of("remote-2"), online().get().orElseThrow());
        assertEquals(List.of("remote-2"), offline().get().orElseThrow());
        assertEquals(2, downloads.get());
    }

    @Test
    void coldOfflineFallsBackWithoutMarkingTheBundleAsFresh() {
        assertEquals(List.of("bundled"), offline().get().orElseThrow());
        assertFalse(Files.exists(path()));
        assertEquals(List.of("bundled"), online().iterator().next());
        assertEquals(0, downloads.get());
    }

    @Test
    void brokenOrIncompatibleCacheIsNotUsed() throws IOException {
        Files.createDirectories(path().getParent());
        Files.writeString(path(), "{");
        assertEquals(List.of("remote-1"), online().get().orElseThrow());
        json.write(path(), new CacheObject<>(0, List.of("obsolete")), false);
        assertEquals(List.of("bundled"), offline().get().orElseThrow());
        assertEquals(List.of("remote-2"), online().get().orElseThrow());
    }

    @Test
    void manualRefreshBypassesFreshnessAndRejectsAnEmptyUpdate() throws IOException {
        online().get();
        Files.setLastModifiedTime(path(), FileTime.from(Instant.now().minus(Duration.ofDays(179))));
        FileTime modified = Files.getLastModifiedTime(path());
        String oldFile = Files.readString(path());
        var source = new VersionIndexSource<>(json, type, 1, path(), Duration.ofDays(180), Duration.ofSeconds(5),
            cached -> {
                assertTrue(cached);
                return Optional.of(downloads.incrementAndGet() == 2 ? List.of() : List.of("new"));
            }, CacheSource.empty(), value -> !value.isEmpty());
        assertEquals(List.of("remote-1"), source.get().orElseThrow());
        assertEquals(1, downloads.get());
        var fallback = source.load(true);
        assertEquals(Status.CACHED, fallback.status());
        assertEquals(List.of("remote-1"), fallback.value());
        assertEquals(oldFile, Files.readString(path()));
        assertEquals(modified, Files.getLastModifiedTime(path()));
        assertEquals(Status.UPDATED, source.load(true).status());
        assertEquals(List.of("new"), offline().get().orElseThrow());
    }

    @Test
    void invalidLocalDataAndANullResponseUseTheBundleWithoutOverwritingTheFile() throws IOException {
        json.write(path(), new CacheObject<>(1, List.of()), false);
        var source = new VersionIndexSource<>(json, type, 1, path(), Duration.ofDays(180), Duration.ofSeconds(5),
            cached -> {
                assertFalse(cached);
                return Optional.empty();
            }, () -> Optional.of(List.of("bundle")), value -> !value.isEmpty());
        String before = Files.readString(path());
        var result = source.load(false);
        assertEquals(before, Files.readString(path()));
        assertEquals(Status.BUNDLED, result.status());
        assertEquals(List.of("bundle"), result.value());
        assertEquals(Status.UPDATED, new VersionIndexSource<>(json, type, 1, path(), Duration.ofDays(180),
            Duration.ofSeconds(5), cached -> Optional.of(List.of("new")), CacheSource.empty(),
            value -> !value.isEmpty()).load(false).status());
    }

    @Test
    void explicitRefreshAndCancellation() {
        online().get();
        assertThrows(UncheckedInterruptedException.class, () -> cache(Duration.ZERO, () -> {
            throw new UncheckedInterruptedException();
        }).get());
        assertEquals(List.of("forced"), cache(Duration.ZERO, () -> Optional.of(List.of("forced"))).get().orElseThrow());
        assertEquals(List.of("forced"), online().get().orElseThrow());
    }

    @Test
    void aStalledRefreshCannotReplaceAnExistingFile() {
        online().get();
        CountDownLatch blocked = new CountDownLatch(1);
        VersionIndexSource<List<String>> source = new VersionIndexSource<>(
            json, type, 1, path(), Duration.ZERO, Duration.ofMillis(100), cached -> {
                try {
                    blocked.await();
                } catch (InterruptedException ignored) {
                    return Optional.of(List.of("late"));
                }
                return Optional.empty();
            }, CacheSource.empty(), value -> !value.isEmpty()
        );
        try {
            assertEquals(List.of("remote-1"), source.get().orElseThrow());
            assertEquals(List.of("remote-1"), offline().get().orElseThrow());
        } finally {
            blocked.countDown();
        }
    }

    @Test
    void concurrentRefreshesLeaveOneCompleteFile() throws Exception {
        try (ExecutorService executor = Executors.newFixedThreadPool(4)) {
            List<Callable<List<String>>> tasks = java.util.stream.IntStream.range(0, 12)
                .<Callable<List<String>>>mapToObj(i -> () -> cache(Duration.ZERO,
                    () -> Optional.of(List.of("data-" + i))).get().orElseThrow())
                .toList();
            List<Future<List<String>>> results = executor.invokeAll(tasks);
            for (int i = 0; i < results.size(); i++) {
                assertEquals(List.of("data-" + i), results.get(i).get());
            }
        }

        assertTrue(offline().get().orElseThrow().getFirst().startsWith("data-"));
        try (var files = Files.list(path().getParent())) {
            assertEquals(List.of(path()), files.toList());
        }
    }
}

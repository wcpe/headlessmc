package io.github.headlesshq.headlessmc.commands.version;

import io.github.headlesshq.headlessmc.console.RecordingConsole;
import io.github.headlesshq.headlessmc.files.cache.Cache;
import io.github.headlesshq.headlessmc.platform.VersionIndex;
import io.github.headlesshq.headlessmc.platform.VersionIndex.Status;
import org.junit.jupiter.api.Test;
import picocli.CommandLine;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RefreshCommandTest {
    private final RecordingConsole console = new RecordingConsole();
    private final AtomicInteger requests = new AtomicInteger();

    private VersionIndex<String> index(String name, Status status) {
        return new VersionIndex<>() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public Cache<String> cache() {
                throw new AssertionError("Refresh must bypass the regular lookup");
            }

            @Override
            public Status refresh() {
                requests.incrementAndGet();
                return status;
            }
        };
    }

    private RefreshCommand command(String... args) {
        var command = new RefreshCommand(List.of(
            index("forge", Status.CACHED), index("neoforge", Status.UPDATED), index("fabric", Status.BUNDLED)
        ), console);
        new CommandLine(command).parseArgs(args);
        return command;
    }

    @Test
    void refreshesEachIndexOnceAndReportsFallbacksSeparately() {
        command().run();
        assertEquals(3, requests.get());
        assertEquals(List.of(
            "Version index fabric: refresh failed, using bundled index",
            "Version index forge: refresh failed, using cached index",
            "Version index neoforge: updated"
        ), console.lines());
    }

    @Test
    void forgeDoesNotMatchNeoForgeAndDuplicateArgumentsAreIgnored() {
        command("Forge", "forge").run();
        assertEquals(1, requests.get());
        assertEquals("Version index forge: refresh failed, using cached index", console.output());
    }

    @Test
    void rejectsUnknownNamesBeforeMakingAnyRequest() {
        var command = command("forge", "missing");
        assertThrows(IllegalArgumentException.class, command::run);
        assertEquals(0, requests.get());
    }
}

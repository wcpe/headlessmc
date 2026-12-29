package io.github.headlesshq.headlessmc.commands.version;

import io.github.headlesshq.headlessmc.console.Console;
import io.github.headlesshq.headlessmc.console.cache.CachedConsole;
import io.github.headlesshq.headlessmc.platform.VersionIndex;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Default;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import picocli.CommandLine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

@Default
@Dependent
@Named("command:version:refresh")
@CommandLine.Command(
    name = "refresh",
    mixinStandardHelpOptions = true,
    description = "Refresh public version indexes, keeping the previous index if an update fails."
)
public class RefreshCommand implements Runnable, CachedConsole.Enabled {
    private final List<VersionIndex<?>> indexes;
    private final Console console;

    @CommandLine.Parameters(paramLabel = "PLATFORM", description = "Exact platform names. Defaults to all indexes.")
    private List<String> platforms = new ArrayList<>();

    @Inject
    public RefreshCommand(@Any Instance<VersionIndex<?>> indexes, Console console) {
        this(indexes.stream().toList(), console);
    }

    RefreshCommand(List<VersionIndex<?>> indexes, Console console) {
        this.indexes = indexes;
        this.console = console;
    }

    @Override
    public void run() {
        List<String> requested = platforms.stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
        for (String name : requested) {
            if (indexes.stream().noneMatch(index -> index.name().equals(name))) {
                throw new IllegalArgumentException("Unknown version index: " + name);
            }
        }

        // Each HTTP source has its own time limit. One slow host should not delay the others.
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var updates = indexes.stream()
                .filter(index -> requested.isEmpty() || requested.contains(index.name()))
                .sorted(Comparator.comparing(VersionIndex::name))
                .map(index -> CompletableFuture.supplyAsync(() -> {
                    String status = switch (index.refresh()) {
                        case UPDATED -> "updated";
                        case CACHED -> "refresh failed, using cached index";
                        case BUNDLED -> "refresh failed, using bundled index";
                    };
                    return "Version index " + index.name() + ": " + status;
                }, executor))
                .toList();
            updates.forEach(update -> console.write(update.join()));
        }
    }
}

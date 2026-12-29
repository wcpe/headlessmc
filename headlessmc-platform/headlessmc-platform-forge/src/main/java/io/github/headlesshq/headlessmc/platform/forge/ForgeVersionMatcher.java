package io.github.headlesshq.headlessmc.platform.forge;

import io.github.headlesshq.headlessmc.platform.PlatformService;
import io.github.headlesshq.headlessmc.platform.VanillaVersionService;
import io.github.headlesshq.headlessmc.platform.VersionID;
import io.github.headlesshq.headlessmc.platform.VersionService;
import io.github.headlesshq.headlessmc.platform.client.DefaultVersionMatcher;
import io.github.headlesshq.headlessmc.version.Version;
import io.github.headlesshq.headlessmc.version.VersionProcessor;
import io.github.headlesshq.headlessmc.version.arg.VersionArg;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Forge and the first NeoForge installers share this exact version id format. */
public class ForgeVersionMatcher extends DefaultVersionMatcher {
    private static final Pattern SHARED_ID = Pattern.compile("(1[.]20[.]1)-forge-(47[.][0-9]+[.][0-9]+)", Pattern.CASE_INSENSITIVE);

    public ForgeVersionMatcher(VanillaVersionService vanilla, VersionService versions) {
        super(vanilla, versions);
    }

    @Override
    public VersionID match(PlatformService platforms, Version version, VersionProcessor processor) {
        Matcher id = SHARED_ID.matcher(version.getId());
        if (id.matches() && (version.getInheritsFrom() == null || id.group(1).equals(version.getInheritsFrom()))) {
            // Substring matching would also assign NeoForge 47.1.104 to Forge 47.1.10.
            return VersionID.resolve(platforms, VersionArg.builder()
                .platform(getPlatformName())
                .version(id.group(1))
                .withBuild(id.group(2))
                .build());
        }

        return super.match(platforms, version, processor);
    }
}

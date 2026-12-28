package io.github.mxnlodyx.patchpilot.scan.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.databind.JsonNode;

final class NpmLockfileParser {
    private static final Pattern INSTALLED_PATH = Pattern.compile(
            "(?:^|/)node_modules/((?:@[a-zA-Z0-9._~-]+/)?[a-zA-Z0-9._~-]+)$");
    private static final Pattern PACKAGE_NAME = Pattern.compile("(?:@[a-zA-Z0-9._~-]+/)?[a-zA-Z0-9._~-]+");
    private static final Pattern VERSION = Pattern.compile(
            "[0-9]+\\.[0-9]+\\.[0-9]+(?:-[0-9A-Za-z.-]+)?(?:\\+[0-9A-Za-z.-]+)?");

    private NpmLockfileParser() {}

    static List<Dependency> parse(JsonNode lockfile) {
        int version = lockfile.path("lockfileVersion").asInt();
        JsonNode packages = lockfile.path("packages");
        if ((version != 2 && version != 3) || !packages.isObject()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Expected an npm lockfile with lockfileVersion 2 or 3");
        }

        var dependencies = new LinkedHashSet<Dependency>();
        for (var entry : packages.properties()) {
            var path = INSTALLED_PATH.matcher(entry.getKey());
            JsonNode metadata = entry.getValue();
            if (!path.find() || metadata.path("link").asBoolean()) {
                continue;
            }

            String name = metadata.path("name").asText(path.group(1));
            String versionText = metadata.path("version").asText("");
            if (PACKAGE_NAME.matcher(name).matches() && VERSION.matcher(versionText).matches()) {
                dependencies.add(new Dependency(name, versionText));
            }
        }
        return List.copyOf(dependencies);
    }

    record Dependency(String name, String version) {}
}

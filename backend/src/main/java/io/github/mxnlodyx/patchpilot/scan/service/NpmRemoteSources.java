package io.github.mxnlodyx.patchpilot.scan.service;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.RemoteSource;
import tools.jackson.databind.JsonNode;

final class NpmRemoteSources {
    private static final List<String> SECTIONS = List.of("dependencies", "devDependencies", "peerDependencies", "optionalDependencies");
    private static final Pattern NAME = Pattern.compile("((?:@[a-zA-Z0-9._~-]+/)?[a-zA-Z0-9._~-]+)(?=@|$)");
    private static final int MAX_SHOWN = 12;

    private NpmRemoteSources() {}

    static List<RemoteSource> inspect(JsonNode manifest, String manifestPath, JsonNode lockfile, String lockfilePath) {
        var sources = new LinkedHashSet<RemoteSource>();
        addSections(sources, manifest, manifestPath, null);
        var overrides = new ArrayDeque<Override>();
        overrides.add(new Override(manifest.path("overrides"), null));
        while (!overrides.isEmpty() && sources.size() < MAX_SHOWN) {
            var parent = overrides.removeFirst();
            for (var entry : parent.node().properties()) {
                String name = ".".equals(entry.getKey()) ? parent.name() : nameOf(entry.getKey());
                if (entry.getValue().isObject()) overrides.add(new Override(entry.getValue(), name));
                else add(sources, name, entry.getValue(), manifestPath, "overrides");
            }
        }
        for (var entry : lockfile.path("packages").properties()) {
            // The empty entry duplicates package.json and resolved URLs for normal registry packages are expected.
            if (entry.getKey().isEmpty()) continue;
            String path = entry.getKey();
            int marker = path.lastIndexOf("node_modules/");
            String name = nameOf(entry.getValue().path("name").asText(marker < 0 ? "" : path.substring(marker + 13)));
            addSections(sources, entry.getValue(), lockfilePath, name);
            addExternalResolution(sources, name, entry.getValue(), lockfilePath);
        }
        if (lockfile.path("lockfileVersion").asInt() == 2) {
            var legacy = new ArrayDeque<Override>();
            legacy.add(new Override(lockfile, null));
            while (!legacy.isEmpty() && sources.size() < MAX_SHOWN) {
                var parent = legacy.removeFirst();
                addExternalResolution(sources, parent.name(), parent.node(), lockfilePath);
                for (var entry : parent.node().path("requires").properties()) {
                    add(sources, nameOf(entry.getKey()), entry.getValue(), lockfilePath, parent.name());
                }
                for (var entry : parent.node().path("dependencies").properties()) {
                    legacy.add(new Override(entry.getValue(), nameOf(entry.getKey())));
                }
            }
        }
        return List.copyOf(sources);
    }

    static List<RemoteSource> unresolvedAtRoot(JsonNode manifest, JsonNode lockfile, String path) {
        var sources = new LinkedHashSet<RemoteSource>();
        for (String section : List.of("dependencies", "devDependencies")) {
            for (var entry : manifest.path(section).properties()) {
                if (!manifest.path("optionalDependencies").has(entry.getKey())
                        && !entry.getValue().equals(lockfile.path("packages").path("node_modules/" + entry.getKey()).path("resolved"))) {
                    add(sources, nameOf(entry.getKey()), entry.getValue(), path, section);
                }
            }
        }
        return List.copyOf(sources);
    }

    private static void addSections(LinkedHashSet<RemoteSource> sources, JsonNode manifest, String path, String parent) {
        for (String section : SECTIONS) {
            for (var entry : manifest.path(section).properties()) {
                add(sources, nameOf(entry.getKey()), entry.getValue(), path, parent == null ? section : parent);
            }
        }
    }

    private static void add(LinkedHashSet<RemoteSource> sources, String name, JsonNode value, String path, String parent) {
        if (name == null || !value.isTextual() || sources.size() >= MAX_SHOWN) return;
        URI url = httpUrl(value.asText());
        if (url != null && url.getHost() != null) sources.add(new RemoteSource(name, url.getHost(), path, parent));
    }

    private static void addExternalResolution(LinkedHashSet<RemoteSource> sources, String name, JsonNode entry, String path) {
        JsonNode resolved = entry.path("resolved");
        if (resolved.isTextual() && !isPublicRegistryUrl(resolved.asText())) add(sources, name, resolved, path, "resolved");
    }

    static boolean isPublicRegistryUrl(String value) {
        URI uri = httpUrl(value);
        return uri != null && "https".equals(uri.getScheme()) && "registry.npmjs.org".equalsIgnoreCase(uri.getHost())
                && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443);
    }

    static URI httpUrl(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()) ? uri : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String nameOf(String value) {
        var matcher = NAME.matcher(value);
        return matcher.lookingAt() ? matcher.group(1) : null;
    }

    private record Override(JsonNode node, String name) {}
}

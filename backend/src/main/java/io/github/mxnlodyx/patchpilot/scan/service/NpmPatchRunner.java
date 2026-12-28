package io.github.mxnlodyx.patchpilot.scan.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class NpmPatchRunner {
    private static final Logger LOGGER = LoggerFactory.getLogger(NpmPatchRunner.class);
    private static final Pattern NPM_VERSION = Pattern.compile("([0-9]{1,4})\\.([0-9]{1,4})\\.[0-9]{1,4}");
    private static final Pattern NPM_ERROR_CODE = Pattern.compile("(?mi)^npm\\s+(?:error|ERR!)\\s+code\\s+([A-Z0-9_]{1,32})\\s*$");
    private static final long MAX_FILE_BYTES = 5 * 1024 * 1024;
    private final Path npmCli;

    NpmPatchRunner(@Value("${patchpilot.patch.npm-cli:${PATCHPILOT_PATCH_NPM_CLI:target/patch-tools/node_modules/npm/bin/npm-cli.js}}")
            String npmCli) {
        this.npmCli = Path.of(npmCli).toAbsolutePath();
    }

    FilesAfterPatch regenerate(String manifest, String lockfile, int lockfileVersion,
            DependencySection section, String name, String version) {
        try (var workspace = openWorkspace()) {
            return workspace.regenerate(manifest, lockfile, lockfileVersion, "install",
                    List.of(section.saveFlag(), "--save-exact", "--", name + "@" + version));
        }
    }

    Workspace openWorkspace() {
        if (!Files.isRegularFile(npmCli)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Patch preview requires a configured npm CLI");
        }

        Path directory = null;
        try {
            directory = Files.createTempDirectory("patchpilot-npm-");
            requireSupportedNpm(directory, directory.resolve("npm-version.txt"));
            try (var launcher = NpmPatchRunner.class.getResourceAsStream("/npm/registry-bundles.cjs")) {
                if (launcher == null) throw new IOException("npm launcher resource is missing");
                Files.copy(launcher, directory.resolve("registry-bundles.cjs"));
            }
            return new Workspace(directory, Files.createFile(directory.resolve("user.npmrc")),
                    Files.createFile(directory.resolve("global.npmrc")));
        } catch (InterruptedException exception) {
            if (directory != null) deleteWorkspace(directory);
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Patch preview was interrupted", exception);
        } catch (IOException | ResponseStatusException exception) {
            if (directory != null) deleteWorkspace(directory);
            if (exception instanceof ResponseStatusException status) throw status;
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not prepare npm for patch preview", exception);
        }
    }

    final class Workspace implements AutoCloseable {
        private final Path directory;
        private final Path userConfig;
        private final Path globalConfig;
        private final long deadline = System.nanoTime() + Duration.ofSeconds(75).toNanos();

        private Workspace(Path directory, Path userConfig, Path globalConfig) {
            this.directory = directory;
            this.userConfig = userConfig;
            this.globalConfig = globalConfig;
        }

        FilesAfterPatch regenerate(String manifest, String lockfile, int lockfileVersion, List<String> transitive) {
            if (transitive.isEmpty()) return regenerate(manifest, lockfile, lockfileVersion, "install", List.of());
            var arguments = new ArrayList<>(List.of("--no-save", "--"));
            arguments.addAll(transitive);
            return regenerate(manifest, lockfile, lockfileVersion, "update", arguments);
        }

        private FilesAfterPatch regenerate(String manifest, String lockfile, int lockfileVersion, String operation,
                List<String> updates) {
            var install = new ArrayList<>(List.of(operation, "--package-lock-only", "--ignore-scripts",
                    "--no-audit", "--no-fund", "--fetch-retries=0", "--loglevel=error", "--prefer-offline",
                    "--registry=https://registry.npmjs.org/", "--allow-git=none", "--allow-remote=none",
                    "--allow-directory=none", "--allow-file=none", "--lockfile-version=" + lockfileVersion,
                    "--userconfig=" + userConfig, "--globalconfig=" + globalConfig,
                    "--cache=" + directory.resolve("npm-cache")));
            install.addAll(updates);
            Path errorOutput = directory.resolve("npm-error.txt");
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw npmTimeout();
            try {
                Path packageJson = Files.writeString(directory.resolve("package.json"), manifest);
                Path packageLock = Files.writeString(directory.resolve("package-lock.json"), lockfile);
                int exit = run(directory, directory.resolve("registry-bundles.cjs"), install, null, errorOutput,
                        Math.min(TimeUnit.SECONDS.toNanos(45), remaining));
                if (exit != 0) throw npmFailure(errorOutput, exit);
                return new FilesAfterPatch(readOutput(packageJson), readOutput(packageLock));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Patch preview was interrupted", exception);
            } catch (IOException exception) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not run npm for patch preview", exception);
            }
        }

        @Override
        public void close() {
            deleteWorkspace(directory);
        }
    }

    private void requireSupportedNpm(Path directory, Path output) throws IOException, InterruptedException {
        int exit = run(directory, null, List.of("--version"), output, null, TimeUnit.SECONDS.toNanos(10));
        String version = exit == 0 && Files.size(output) < 128 ? Files.readString(output).strip() : "";
        var matcher = NPM_VERSION.matcher(version);
        if (!matcher.matches() || Integer.parseInt(matcher.group(1)) < 11
                || (Integer.parseInt(matcher.group(1)) == 11 && Integer.parseInt(matcher.group(2)) < 15)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Patch preview requires npm 11.15 or newer");
        }
    }

    ResponseStatusException npmFailure(Path errorOutput, int exitCode) throws IOException {
        try (var input = Files.newInputStream(errorOutput)) {
            var matcher = NPM_ERROR_CODE.matcher(new String(input.readNBytes(16_384), StandardCharsets.UTF_8));
            String code = matcher.find() ? matcher.group(1).toUpperCase(java.util.Locale.ROOT) : "";
            return switch (code) {
                case "ERESOLVE" -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "npm ERESOLVE: dependency or peer dependency versions conflict");
                case "ETARGET", "ENOVERSIONS", "E404" -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "npm " + code + ": a required version is unavailable on the public registry");
                case "EOVERRIDE" -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "npm EOVERRIDE: the requested version conflicts with a package.json override");
                case "EALLOWREMOTE" -> new RemoteDependencyBlocked();
                case "EALLOWGIT", "EALLOWFILE", "EALLOWDIRECTORY", "EUNSUPPORTEDPROTOCOL" ->
                        new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                                "npm " + code + ": the project references a dependency outside the public npm registry");
                case "E401", "E403" -> new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "npm " + code + ": the registry denied access to a dependency");
                case "EBADENGINE" -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "npm EBADENGINE: a dependency requires a different Node.js or npm version");
                case "EAI_AGAIN", "ENOTFOUND", "ETIMEDOUT", "ECONNREFUSED", "ECONNRESET" ->
                        new ResponseStatusException(HttpStatus.BAD_GATEWAY, "npm could not reach the public registry (" + code + ")");
                default -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, code.isEmpty()
                        ? "npm exited with status " + exitCode + " without a dependency error code"
                        : "npm " + code + ": dependency resolution failed");
            };
        }
    }

    private int run(Path directory, Path launcher, List<String> arguments, Path output, Path errorOutput, long timeoutNanos)
            throws IOException, InterruptedException {
        var command = new ArrayList<>(List.of("node"));
        if (launcher != null) command.add(launcher.toString());
        command.add(npmCli.toString());
        command.addAll(arguments);
        var builder = new ProcessBuilder(command)
                .directory(directory.toFile())
                .redirectError(errorOutput == null ? ProcessBuilder.Redirect.DISCARD
                        : ProcessBuilder.Redirect.to(errorOutput.toFile()))
                .redirectOutput(output == null ? ProcessBuilder.Redirect.DISCARD
                        : ProcessBuilder.Redirect.to(output.toFile()));

        // npm only needs the executable search path and Windows system paths.
        var environment = builder.environment();
        environment.keySet().removeIf(name -> !name.equalsIgnoreCase("PATH")
                && !name.equalsIgnoreCase("SystemRoot") && !name.equalsIgnoreCase("WINDIR"));
        var temporaryPath = directory.toString();
        environment.put("TMPDIR", temporaryPath);
        environment.put("TEMP", temporaryPath);
        environment.put("TMP", temporaryPath);

        Process process = builder.start();
        try {
            process.getOutputStream().close();
            if (!process.waitFor(timeoutNanos, TimeUnit.NANOSECONDS)) throw npmTimeout();
            return process.exitValue();
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
        }
    }

    private ResponseStatusException npmTimeout() {
        return new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "npm timed out preparing the preview");
    }

    private String readOutput(Path path) throws IOException {
        if (Files.size(path) > MAX_FILE_BYTES) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Generated file exceeds 5 MiB");
        }
        return Files.readString(path);
    }

    private void deleteWorkspace(Path directory) {
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException exception) {
            LOGGER.warn("Could not remove a temporary npm preview workspace", exception);
        }
    }

    record FilesAfterPatch(String manifest, String lockfile) {}

    static final class RemoteDependencyBlocked extends ResponseStatusException {
        RemoteDependencyBlocked() {
            this("npm EALLOWREMOTE: npm blocked a dependency referenced by a tarball URL");
        }
        RemoteDependencyBlocked(String reason) {
            super(HttpStatus.UNPROCESSABLE_ENTITY, reason);
        }
    }

    enum DependencySection {
        PRODUCTION("dependencies", "--save-prod"),
        DEVELOPMENT("devDependencies", "--save-dev");

        private final String manifestKey;
        private final String saveFlag;

        DependencySection(String manifestKey, String saveFlag) {
            this.manifestKey = manifestKey;
            this.saveFlag = saveFlag;
        }

        String manifestKey() {
            return manifestKey;
        }

        String saveFlag() {
            return saveFlag;
        }
    }
}

package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NpmPatchRunnerTest {
    @TempDir Path directory;
    private final NpmPatchRunner npm = new NpmPatchRunner("unused-test-npm-cli.js");

    @Test
    void keepsResolverCodesAndDoesNotExposeRawRegistryErrors() throws IOException {
        var output = Files.writeString(directory.resolve("npm-error.txt"),
                "npm error code E404\nnpm error 404 registry details with private package metadata\n");
        assertThat(npm.npmFailure(output, 1).getReason())
                .isEqualTo("npm E404: a required version is unavailable on the public registry");
        Files.writeString(output, "npm ERR! code EUNSUPPORTEDPROTOCOL\nnpm ERR! local path details\n");
        assertThat(npm.npmFailure(output, 1).getReason()).contains("EUNSUPPORTEDPROTOCOL").doesNotContain("local path");
        Files.writeString(output, "npm error code EUNKNOWN\n");
        assertThat(npm.npmFailure(output, 1).getReason()).contains("EUNKNOWN");
        Files.writeString(output, "unexpected unstructured details\n");
        assertThat(npm.npmFailure(output, 2).getReason()).contains("exited with status 2").doesNotContain("unstructured details");
    }
}

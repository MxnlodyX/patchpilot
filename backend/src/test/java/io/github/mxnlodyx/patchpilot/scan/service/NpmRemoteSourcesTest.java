package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import io.github.mxnlodyx.patchpilot.scan.dto.BatchPatchResponse.RemoteSource;
import tools.jackson.databind.json.JsonMapper;

class NpmRemoteSourcesTest {
    @Test
    void reportsPackageAndHostnameWithoutCredentialsOrOrdinaryRegistryTarballs() {
        var mapper = new JsonMapper();
        var manifest = mapper.readTree("""
                {"funding":"https://donate.example","overrides":{"tool@^2.0.0":{"@acme/lib":"https://user:secret@artifacts.example/lib.tgz?token=secret"}}}
                """);
        var lockfile = mapper.readTree("""
                {"packages":{"":{},
                    "node_modules/@acme/parent":{"resolved":"https://registry.npmjs.org/parent.tgz",
                        "dependencies":{"child":"https://mirror.example/child.tgz"}},
                    "node_modules/custom":{"resolved":"https://tarballs.example/custom.tgz"},
                    "workspace-dir":{"name":"workspace","dependencies":{"unrelated":"1.2.3"}}
                }}
                """);

        assertThat(NpmRemoteSources.inspect(manifest, "package.json", lockfile, "package-lock.json"))
                .containsExactly(new RemoteSource("@acme/lib", "artifacts.example", "package.json", "overrides"),
                        new RemoteSource("child", "mirror.example", "package-lock.json", "@acme/parent"),
                        new RemoteSource("custom", "tarballs.example", "package-lock.json", "resolved"));
    }
}

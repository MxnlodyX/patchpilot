package io.github.mxnlodyx.patchpilot.scan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.scan.service.NpmLockfileParser.Dependency;
import tools.jackson.databind.json.JsonMapper;

class NpmLockfileParserTest {
    private final JsonMapper mapper = new JsonMapper();

    @Test
    void preservesScopedAliasesAndDifferentVersionsButDropsDuplicatePairs() {
        var lockfile = mapper.readTree("""
                {
                  "lockfileVersion": 3,
                  "packages": {
                    "": { "name": "root", "version": "1.0.0" },
                    "packages/local": { "name": "local", "version": "1.0.0" },
                    "node_modules/local": { "resolved": "packages/local", "link": true },
                    "node_modules/alias": { "name": "@example/lib", "version": "1.0.0" },
                    "node_modules/a/node_modules/@example/lib": { "version": "1.0.0" },
                    "node_modules/b/node_modules/@example/lib": { "version": "2.0.0" }
                  }
                }
                """);

        assertThat(NpmLockfileParser.parse(lockfile))
                .containsExactly(new Dependency("@example/lib", "1.0.0"), new Dependency("@example/lib", "2.0.0"));
    }

    @Test
    void rejectsUnsupportedLockfileInsteadOfReturningNoFindings() {
        var lockfile = mapper.readTree("""
                { "lockfileVersion": 1, "dependencies": {} }
                """);

        assertThatThrownBy(() -> NpmLockfileParser.parse(lockfile))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("lockfileVersion 2 or 3");
    }
}

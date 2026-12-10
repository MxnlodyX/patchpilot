package io.github.mxnlodyx.patchpilot.scan.dto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record BatchPatchResponse(String repository, String branch, String baseCommitSha, List<Upgrade> upgrades,
                                 List<Skipped> skipped, List<PatchResponse.FileChange> files, List<ProjectBlocker> blockers) {
    @JsonProperty("previewFingerprint")
    public String previewFingerprint() {
        if (upgrades.isEmpty() || files.isEmpty()) return null;
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            add(digest, repository);
            add(digest, branch);
            add(digest, baseCommitSha);
            for (var file : files.stream().sorted(Comparator.comparing(PatchResponse.FileChange::path)).toList()) {
                add(digest, file.path());
                add(digest, file.after());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void add(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array());
        digest.update(bytes);
    }

    public record Upgrade(String packageName, String installedVersion, String targetVersion, String lockfilePath) {}
    public record Skipped(String packageName, String installedVersion, String lockfilePath, String reason, boolean projectBlocked) {
        public Skipped(String packageName, String installedVersion, String lockfilePath, String reason) {
            this(packageName, installedVersion, lockfilePath, reason, false);
        }
    }
    public record ProjectBlocker(String lockfilePath, String reason, int affectedSelections, List<RemoteSource> sources) {}
    public record RemoteSource(String packageName, String hostname, String file, String declaredBy) {}
}

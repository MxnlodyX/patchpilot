package io.github.mxnlodyx.patchpilot.scan.dto;

import java.util.List;

public record BatchPatchResponse(String repository, String branch, String baseCommitSha, List<Upgrade> upgrades,
                                 List<Skipped> skipped, List<PatchResponse.FileChange> files, List<ProjectBlocker> blockers) {
    public record Upgrade(String packageName, String installedVersion, String targetVersion, String lockfilePath) {}
    public record Skipped(String packageName, String installedVersion, String lockfilePath, String reason, boolean projectBlocked) {
        public Skipped(String packageName, String installedVersion, String lockfilePath, String reason) {
            this(packageName, installedVersion, lockfilePath, reason, false);
        }
    }
    public record ProjectBlocker(String lockfilePath, String reason, int affectedSelections, List<RemoteSource> sources) {}
    public record RemoteSource(String packageName, String hostname, String file, String declaredBy) {}
}

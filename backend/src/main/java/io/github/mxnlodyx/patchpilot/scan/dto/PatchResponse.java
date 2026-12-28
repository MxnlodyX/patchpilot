package io.github.mxnlodyx.patchpilot.scan.dto;

import java.util.List;

public record PatchResponse(String repository, String branch, String baseCommitSha, String packageName,
                            String installedVersion, String targetVersion, List<FileChange> files) {
    public record FileChange(String path, String before, String after) {}
}

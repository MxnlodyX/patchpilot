package io.github.mxnlodyx.patchpilot.scan.dto;

import java.util.List;

public record BranchListResponse(String defaultBranch, List<String> branches) {}

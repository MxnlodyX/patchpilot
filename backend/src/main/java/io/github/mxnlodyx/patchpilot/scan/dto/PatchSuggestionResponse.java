package io.github.mxnlodyx.patchpilot.scan.dto;

import java.util.List;

public record PatchSuggestionResponse (
    String ecosystem,
    String packageName,
    String installedVersion,
    List<String>  advisoryIds,
    String suggestedVersion
) {}

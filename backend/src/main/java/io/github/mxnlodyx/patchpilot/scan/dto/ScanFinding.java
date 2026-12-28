package io.github.mxnlodyx.patchpilot.scan.dto;

public record ScanFinding(String advisoryId, String ecosystem, String packageName, String installedVersion) {}

package io.github.mxnlodyx.patchpilot.scan.dto;

public record PatchPullRequestResponse(long number, String url, String branch, String status) {}

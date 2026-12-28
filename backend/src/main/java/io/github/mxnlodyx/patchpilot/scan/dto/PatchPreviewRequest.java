package io.github.mxnlodyx.patchpilot.scan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PatchPreviewRequest(
        @NotBlank @Size(max = 214) String packageName,
        @NotBlank @Size(max = 128) String installedVersion,
        @Size(max = 1024) String lockfilePath
) {}

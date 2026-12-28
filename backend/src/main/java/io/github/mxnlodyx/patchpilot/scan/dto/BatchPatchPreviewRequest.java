package io.github.mxnlodyx.patchpilot.scan.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BatchPatchPreviewRequest(@NotEmpty List<@NotNull @Valid Selection> dependencies) {
    public record Selection(@NotBlank @Size(max = 214) String packageName,
                            @NotBlank @Size(max = 128) String installedVersion) {}
}

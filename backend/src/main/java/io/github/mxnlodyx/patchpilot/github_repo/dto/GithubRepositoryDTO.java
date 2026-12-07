package io.github.mxnlodyx.patchpilot.github_repo.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record GithubRepositoryDTO(
    @JsonProperty("id")
    Long githubId,
    @JsonProperty("name")
    String name,
    @JsonProperty("full_name")
    String fullName,
    @JsonProperty("html_url")
    String htmlUrl,
    @JsonProperty("private")
    boolean privateRepository
) {

}

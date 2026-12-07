package io.github.mxnlodyx.patchpilot.github_repo.service;

import java.util.List;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import io.github.mxnlodyx.patchpilot.github_repo.dto.GithubRepositoryDTO;

@Service
public class GithubRepositoryService {
    private final RestClient restClient;
    GithubRepositoryService(RestClient.Builder builder) {
        this.restClient = builder.baseUrl("https://api.github.com").build();
    }
    public List<GithubRepositoryDTO> listRepositories(String accessToken) {
        List<GithubRepositoryDTO> repositories = restClient.get()
                .uri("/user/repos?visibility=all")
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .body(new ParameterizedTypeReference<List<GithubRepositoryDTO>>() {
                });
        if (repositories == null) {
            throw new IllegalStateException("GitHub returned an empty response body");
        }
        return repositories;
    }
}

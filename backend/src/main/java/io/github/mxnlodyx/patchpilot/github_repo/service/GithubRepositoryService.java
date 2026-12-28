package io.github.mxnlodyx.patchpilot.github_repo.service;

import java.util.List;
import java.util.Optional;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import io.github.mxnlodyx.patchpilot.github_repo.dto.GithubRepositoryDTO;

@Service
public class GithubRepositoryService {
    private final RestClient restClient;

    GithubRepositoryService(RestClient.Builder builder) {
        this.restClient = builder.baseUrl("https://api.github.com").build();
    }

    public List<GithubRepositoryDTO> listRepositories(String accessToken) {
        return fetchRepositoryPage(accessToken, 1, 30).getBody();
    }

    public Optional<GithubRepositoryDTO> findAccessibleRepository(String accessToken, Long githubRepoId) {
        for (int page = 1; ; page++) {
            var response = fetchRepositoryPage(accessToken, page, 100);
            var repository = response.getBody().stream()
                    .filter(candidate -> githubRepoId.equals(candidate.githubId()))
                    .findFirst();

            if (repository.isPresent()) {
                if (repository.get().fullName() == null || repository.get().fullName().isBlank()) {
                    throw new RestClientException("GitHub did not return a repository full name");
                }
                return repository;
            }
            if (response.getHeaders().getOrEmpty(HttpHeaders.LINK).stream()
                    .noneMatch(link -> link.contains("rel=\"next\""))) {
                return Optional.empty();
            }
        }
    }

    private ResponseEntity<List<GithubRepositoryDTO>> fetchRepositoryPage(String accessToken, int page, int pageSize) {
        var response = restClient.get()
                .uri("/user/repos?visibility=all&page={page}&per_page={pageSize}", page, pageSize)
                .headers(headers -> headers.setBearerAuth(accessToken))
                .retrieve()
                .toEntity(new ParameterizedTypeReference<List<GithubRepositoryDTO>>() {});
        if (!response.hasBody()) {
            throw new RestClientException("GitHub returned an empty response body");
        }
        return response;
    }
}

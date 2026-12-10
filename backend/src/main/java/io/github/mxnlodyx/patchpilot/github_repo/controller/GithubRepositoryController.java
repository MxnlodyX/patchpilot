package io.github.mxnlodyx.patchpilot.github_repo.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import io.github.mxnlodyx.patchpilot.github_repo.dto.GithubRepositoryDTO;
import io.github.mxnlodyx.patchpilot.github_repo.dto.TrackedRepositoryResponse;
import io.github.mxnlodyx.patchpilot.github_repo.entity.TrackGitRepo;
import io.github.mxnlodyx.patchpilot.github_repo.service.GithubRepositoryService;
import io.github.mxnlodyx.patchpilot.github_repo.service.TrackGitRepoService;

@RestController
@RequestMapping("/api/github/repositories")
public class GithubRepositoryController {

    private final TrackGitRepoService trackGitRepoService;
    private final GithubRepositoryService repositoryService;

    public GithubRepositoryController(GithubRepositoryService repositoryService, TrackGitRepoService trackGitRepoService) {
        this.repositoryService = repositoryService;
        this.trackGitRepoService = trackGitRepoService;
    }

    @GetMapping("/getrepo")
    public List<GithubRepositoryDTO> getRepository(
            @RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient githubClient) {
        String accessToken = githubClient.getAccessToken().getTokenValue();
        return repositoryService.listRepositories(accessToken);
    }

    @PostMapping("/track")
    public TrackedRepositoryResponse trackRepository(
            @AuthenticationPrincipal OAuth2User principal,
            @RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient githubClient,
            @RequestParam("githubRepoId") Long githubRepoId) {
        if (githubRepoId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "githubRepoId must be positive");
        }

        UUID userId = UUID.fromString(principal.getAttribute("userId"));
        String accessToken = githubClient.getAccessToken().getTokenValue();
        GithubRepositoryDTO repository;
        try {
            repository = repositoryService.findAccessibleRepository(accessToken, githubRepoId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not found"));
        } catch (RestClientException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not verify repository access with GitHub", e);
        }

        TrackGitRepo tracked = trackGitRepoService.track(userId, repository.githubId(), repository.fullName());
        return new TrackedRepositoryResponse(
                tracked.getId(), tracked.getGithubRepoId(), tracked.getFullName(), tracked.getCreatedAt());
    }
}

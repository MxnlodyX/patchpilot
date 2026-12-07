package io.github.mxnlodyx.patchpilot.github_repo.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.github.mxnlodyx.patchpilot.github_repo.dto.GithubRepositoryDTO;
import io.github.mxnlodyx.patchpilot.github_repo.service.GithubRepositoryService;

import java.util.List;

import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.annotation.RegisteredOAuth2AuthorizedClient;
import org.springframework.web.bind.annotation.GetMapping;


@RestController
@RequestMapping("/api/github/repositories")
public class GithubRepositoryController {
    
    private final GithubRepositoryService repositoryService;

    public GithubRepositoryController(GithubRepositoryService repositoryService) {
        this.repositoryService = repositoryService;
    }


    @GetMapping("/getrepo")
    public List<GithubRepositoryDTO> getRepository(@RegisteredOAuth2AuthorizedClient("github") OAuth2AuthorizedClient  githubClient) {
        String accessToken = githubClient.getAccessToken().getTokenValue();
        return repositoryService.listRepositories(accessToken);
    }
    
}

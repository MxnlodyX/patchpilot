package io.github.mxnlodyx.patchpilot.auth.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

import io.github.mxnlodyx.patchpilot.user.entity.User;
import io.github.mxnlodyx.patchpilot.user.service.UserService;

@Service
public class CustomOAuth2UserService extends DefaultOAuth2UserService {
    private final UserService userService;

    public CustomOAuth2UserService(UserService userService) {
        this.userService = userService;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {

        // Fetch user attributes from GitHub
        OAuth2User oauth2User = super.loadUser(userRequest);

        // Extract Github attributes
        Number githubId = oauth2User.getAttribute("id");
        String githubUsername = oauth2User.getAttribute("login");
        String email = oauth2User.getAttribute("email");
        String fullName = oauth2User.getAttribute("name");
        String avatarUrl = oauth2User.getAttribute("avatar_url");

        if (githubId == null || githubUsername == null) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("invalid_user_info"));
        }

        // Create or update user in PGSQL
        User user;

        try {
            user = userService.upsertGithubUser(
                    githubId.longValue(),
                    githubUsername,
                    email,
                    fullName,
                    avatarUrl);
        } catch (IllegalStateException e) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("account_disabled"),
                    e.getMessage());
        }

        // Map Application role to spring Security authority
        Set<GrantedAuthority> authorities = new HashSet<>(oauth2User.getAuthorities());

        authorities.add(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));

        // Add PatchPilot identity to printcipal attributes
        Map<String, Object> attributes = new HashMap<>(oauth2User.getAttributes());

        attributes.put("userId", user.getId().toString());
        attributes.put("role", user.getRole().name());

        // Return authenticated principal
        return new DefaultOAuth2User(
                authorities,
                attributes,
                "id");

    }
}


package io.github.mxnlodyx.patchpilot.auth.controller;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;

import io.github.mxnlodyx.patchpilot.auth.dto.CsrfResponse;

import io.github.mxnlodyx.patchpilot.auth.dto.UserResponse;
import io.github.mxnlodyx.patchpilot.user.entity.Role;

@RestController
@RequestMapping("/api/auth")
public class AuthController {


    @GetMapping("/csrf")
    public ResponseEntity<CsrfResponse> getCsrfToken(CsrfToken csrfToken) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(csrfToken.getHeaderName(), csrfToken.getToken()));
    }
    @GetMapping("/me")
    public UserResponse getCurrentUser(
            @AuthenticationPrincipal OAuth2User principal) {

        String userId = principal.getAttribute("userId");
        Number githubId = principal.getAttribute("id");
        String role = principal.getAttribute("role");

        return new UserResponse(
                UUID.fromString(userId),
                githubId.longValue(),
                principal.getAttribute("login"),
                principal.getAttribute("name"),
                principal.getAttribute("avatar_url"),
                Role.valueOf(role));
    }
}

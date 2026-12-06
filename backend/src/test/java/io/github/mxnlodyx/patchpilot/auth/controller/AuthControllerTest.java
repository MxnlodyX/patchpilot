package io.github.mxnlodyx.patchpilot.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.jayway.jsonpath.JsonPath;

import io.github.mxnlodyx.patchpilot.auth.service.CustomOAuth2UserService;
import io.github.mxnlodyx.patchpilot.config.SecurityConfig;

@WebMvcTest(
        controllers = AuthController.class,
        properties = {
            "spring.security.oauth2.client.registration.github.client-id=test-client",
            "spring.security.oauth2.client.registration.github.client-secret=test-secret"
        })
@Import(SecurityConfig.class)
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CustomOAuth2UserService customOAuth2UserService;

    @Value("${server.servlet.session.cookie.name}")
    private String sessionCookieName;

    @Test
    void currentUserReturnsUnauthorizedWithoutSession() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutReturnsForbiddenWithoutCsrfToken() throws Exception {
        MockHttpSession session = signedInSession();

        mockMvc.perform(post("/api/auth/logout").session(session))
                .andExpect(status().isForbidden());

        assertThat(session.isInvalid()).isFalse();
    }

    @Test
    void logoutWithCsrfTokenInvalidatesSession() throws Exception {
        MockHttpSession session = signedInSession();

        String csrfResponse = mockMvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String headerName = JsonPath.read(csrfResponse, "$.headerName");
        String token = JsonPath.read(csrfResponse, "$.token");

        mockMvc.perform(post("/api/auth/logout")
                        .session(session)
                        .header(headerName, token))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge(sessionCookieName, 0));

        assertThat(session.isInvalid()).isTrue();

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized());
    }

    private MockHttpSession signedInSession() {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        var principal = new DefaultOAuth2User(
                authorities,
                Map.of(
                        "id", 123L,
                        "login", "test-user",
                        "userId", "48e9f379-f185-4ca0-9bb2-5ce1731646c4",
                        "role", "USER"),
                "id");

        var authentication = new OAuth2AuthenticationToken(
                principal, authorities, "github");
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);

        var session = new MockHttpSession();
        session.setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                context);
        return session;
    }
}

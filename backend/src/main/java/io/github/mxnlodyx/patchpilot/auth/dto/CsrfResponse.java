package io.github.mxnlodyx.patchpilot.auth.dto;

/**
 * A record representing a CSRF response with a header name and token.
 */
public record CsrfResponse(String headerName, String token) {
}
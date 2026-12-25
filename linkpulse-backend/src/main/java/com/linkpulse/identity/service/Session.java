package com.linkpulse.identity.service;

import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;

/**
 * A session that was started or continued.
 *
 * @param response     the response body
 * @param refreshToken belongs in the HttpOnly cookie only, which is why it isn't part of the response
 */
public record Session(AuthResponse response, String refreshToken) {

    /** Without the refresh token, which must not end up in a log. */
    @Override
    public String toString() {
        return "Session[userId=" + response.getUserId() + "]";
    }
}

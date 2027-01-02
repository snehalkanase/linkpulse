package com.linkpulse.identity.dto;

import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;
import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.service.Session;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Spring's debug log, which is on in development, prints every request and response body. */
class SecretsInLogsTests {

    @ParameterizedTest
    @MethodSource("bodiesWithASecret")
    void passwordsAndTokensAreNotPrinted(Object body) {
        assertThat(body.toString()).doesNotContain("s3cret").contains(body.getClass().getSimpleName());
    }

    static Stream<Object> bodiesWithASecret() {
        AuthResponse response = AuthResponse.builder().token("s3cret").email("a@example.com").build();
        return Stream.of(
                LoginRequest.builder().email("a@example.com").password("s3cret").build(),
                RegisterRequest.builder().email("a@example.com").password("s3cret").build(),
                new AcceptInvitationRequest("Ann", "s3cret"),
                new VerifyEmailRequest("s3cret"),
                new ConfirmPasswordResetRequest("s3cret", "s3cret"),
                new ChangePasswordRequest("s3cret", "s3cret"),
                response,
                new AcceptInvitationResponse(null, response),
                new Session(response, "s3cret"));
    }
}

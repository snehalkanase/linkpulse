package com.linkpulse.identity.service;

import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.exception.UnauthorizedException;
import com.linkpulse.tenancy.service.InvitationService;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.OrganizationService;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTests {

    /** Checking a password takes long enough to measure. Skipping it would reveal that the email is unknown. */
    @Test
    void unknownEmailTakesAsLongAsAWrongPassword() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(any())).thenReturn("hash of nobody's password");
        AuthService service = new AuthService(mock(UserRepository.class), mock(OrganizationService.class),
                mock(MembershipService.class), encoder, mock(TokenService.class), mock(RefreshTokenService.class),
                mock(InvitationService.class), mock(EmailVerificationService.class), mock(TransactionTemplate.class));

        assertThatThrownBy(() -> service.login(
                LoginRequest.builder().email("nobody@example.com").password("guess").build(), null))
                .isInstanceOf(UnauthorizedException.class);

        verify(encoder).matches("guess", "hash of nobody's password");
    }
}

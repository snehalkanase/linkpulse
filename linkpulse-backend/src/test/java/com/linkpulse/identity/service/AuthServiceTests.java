package com.linkpulse.identity.service;

import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.exception.UnauthorizedException;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.service.MembershipService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTests {

    private final Locale originalLocale = Locale.getDefault();
    private final UserRepository userRepository = mock(UserRepository.class);
    private final OrganizationRepository organizationRepository = mock(OrganizationRepository.class);
    private final AuthService authService = new AuthService(userRepository, organizationRepository,
            mock(MembershipService.class), mock(PasswordEncoder.class), mock(TokenService.class),
            mock(RefreshTokenService.class));

    @AfterEach
    void restoreLocale() {
        Locale.setDefault(originalLocale);
    }

    /** In Turkish, "i".toUpperCase() is "İ", so a locale-dependent lookup misses the stored "PILOT". */
    @Test
    void codeLookupDoesNotDependOnTheServerLocale() {
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        Organization org = new Organization();
        org.setId(UUID.randomUUID());
        org.setName("Pilot");
        org.setCode("PILOT");
        when(organizationRepository.findByCode("PILOT")).thenReturn(Optional.of(org));
        when(userRepository.save(any())).then(returnsFirstArg());

        authService.register(RegisterRequest.builder().email("a@example.com").password("password1")
                .name("A").organizationCode(" pilot ").build(), null);

        verify(organizationRepository).findByCode("PILOT");
    }

    /** Checking a password takes long enough to measure. Skipping it would reveal that the email is unknown. */
    @Test
    void unknownEmailTakesAsLongAsAWrongPassword() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(any())).thenReturn("hash of nobody's password");
        AuthService service = new AuthService(userRepository, organizationRepository,
                mock(MembershipService.class), encoder, mock(TokenService.class), mock(RefreshTokenService.class));

        assertThatThrownBy(() -> service.login(
                LoginRequest.builder().email("nobody@example.com").password("guess").build(), null))
                .isInstanceOf(UnauthorizedException.class);

        verify(encoder).matches("guess", "hash of nobody's password");
    }
}

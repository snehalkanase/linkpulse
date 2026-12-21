package com.linkpulse.service;

import com.linkpulse.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.entities.Organization;
import com.linkpulse.entities.Role;
import com.linkpulse.repositories.OrganizationRepository;
import com.linkpulse.repositories.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTests {

    private final Locale originalLocale = Locale.getDefault();
    private final UserRepository userRepository = mock(UserRepository.class);
    private final OrganizationRepository organizationRepository = mock(OrganizationRepository.class);
    private final AuthService authService = new AuthService(userRepository, organizationRepository);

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
                .name("A").organizationCode(" pilot ").role(Role.USER).build());

        verify(organizationRepository).findByCode("PILOT");
    }
}

package com.linkpulse.tenancy.service;

import com.linkpulse.shared.exception.BadRequestException;
import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.repository.WorkspaceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrganizationServiceTests {

    private final OrganizationRepository repository = mock(OrganizationRepository.class);
    private final OrganizationService service = new OrganizationService(repository, mock(WorkspaceRepository.class));

    @Test
    void codeIsTrimmedAndUpperCased() {
        when(repository.save(any())).then(returnsFirstArg());

        Organization saved = service.createOrganization(org("  MixedCase "));

        assertThat(saved.getCode()).isEqualTo("MIXEDCASE");
    }

    @Test
    void codeDifferingOnlyByCaseIsAConflict() {
        when(repository.existsByCode("ACME")).thenReturn(true);

        assertThatThrownBy(() -> service.createOrganization(org("acme")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("ACME");
        verify(repository, never()).save(any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void missingCodeIsABadRequest(String code) {
        assertThatThrownBy(() -> service.createOrganization(org(code)))
                .isInstanceOf(BadRequestException.class);
        verify(repository, never()).save(any());
    }

    private static Organization org(String code) {
        Organization org = new Organization();
        org.setName("Acme");
        org.setCode(code);
        return org;
    }
}

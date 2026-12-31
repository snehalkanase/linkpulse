package com.linkpulse.identity.service;

import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.persistence.BaseEntity;
import com.linkpulse.tenancy.service.UserDirectory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class RepositoryUserDirectory implements UserDirectory {

    private final UserRepository userRepository;

    @Override
    public Optional<UUID> findIdByEmail(String email) {
        return userRepository.findByEmail(email).map(BaseEntity::getId);
    }
}

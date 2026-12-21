package com.linkpulse.service;

import com.linkpulse.exception.BadRequestException;
import com.linkpulse.exception.ConflictException;
import com.linkpulse.exception.UnauthorizedException;
import com.linkpulse.dto.AuthDTOs.AuthResponse;
import com.linkpulse.dto.AuthDTOs.LoginRequest;
import com.linkpulse.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.entities.Organization;
import com.linkpulse.entities.User;
import com.linkpulse.repositories.OrganizationRepository;
import com.linkpulse.repositories.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new ConflictException("User with email '" + request.getEmail() + "' already exists.");
        }
        if (request.getOrganizationCode() == null || request.getOrganizationCode().isBlank()) {
            throw new BadRequestException("Organization code is required.");
        }
        Organization organization = organizationRepository
                .findByCode(request.getOrganizationCode().trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new BadRequestException("Invalid organization code"));

        if (request.getRole() == null) {
            throw new BadRequestException("User Role is required.");
        }

        // org.setCode(orgCode);
        // org.setPlanType("FREE");
        // Organization savedOrg = organizationRepository.save(org);

        User user = new User();
        user.setEmail(request.getEmail().toLowerCase());
        user.setPasswordHash(request.getPassword()); // In production, BCryptPasswordEncoder
        user.setName(request.getName());
        user.setRole(request.getRole());
        user.setVerified(true);
        user.setOrganization(organization);

        User savedUser = userRepository.save(user);

        return AuthResponse.builder()
                .token("mock-jwt-token-" + savedUser.getId())
                .userId(savedUser.getId())
                .email(savedUser.getEmail())
                .name(savedUser.getName())
                .role(savedUser.getRole())
                .organizationId(organization.getId())
                .organizationName(organization.getName())
                .build();
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail().trim().toLowerCase())
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!request.getPassword().equals(user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }

        Organization org = user.getOrganization();

        return AuthResponse.builder()
                .token("mock-jwt-token-" + user.getId())
                .userId(user.getId())
                .email(user.getEmail())
                .name(user.getName())
                .role(user.getRole())
                .organizationId(org != null ? org.getId() : null)
                .organizationName(org != null ? org.getName() : "Default Org")
                .build();
    }
}

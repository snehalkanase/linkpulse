package com.linkpulse.identity.service;

import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;
import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.entity.Role;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.exception.BadRequestException;
import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.shared.exception.UnauthorizedException;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.repository.OrganizationRepository;
import com.linkpulse.tenancy.service.MembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final MembershipService membershipService;
    private final PasswordEncoder passwordEncoder;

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
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setName(request.getName());
        user.setRole(request.getRole());
        user.setVerified(true);
        user.setOrganization(organization);

        User savedUser = userRepository.save(user);

        // Same mapping as V5 uses for users who registered before memberships existed.
        boolean admin = savedUser.getRole() == Role.ADMIN;
        membershipService.join(organization, savedUser.getId(),
                admin ? OrgRole.OWNER : OrgRole.MEMBER,
                admin ? WorkspaceRole.ADMIN : WorkspaceRole.MEMBER);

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

    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail().trim().toLowerCase())
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }
        // Only now is the password known, so this is the moment to replace a bcrypt or weaker hash.
        if (passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
            user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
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

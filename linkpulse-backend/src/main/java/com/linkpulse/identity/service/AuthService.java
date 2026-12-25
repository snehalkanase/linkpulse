package com.linkpulse.identity.service;

import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;
import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.entity.RefreshToken;
import com.linkpulse.identity.entity.Role;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.exception.BadRequestException;
import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.shared.exception.ForbiddenException;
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
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final MembershipService membershipService;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokenService;

    @Transactional
    public Session register(RegisterRequest request, String userAgent) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new ConflictException("User with email '" + request.getEmail() + "' already exists.");
        }
        if (request.getOrganizationCode() == null || request.getOrganizationCode().isBlank()) {
            throw new BadRequestException("Organization code is required.");
        }
        Organization organization = organizationRepository
                .findByCode(request.getOrganizationCode().trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new BadRequestException("Invalid organization code"));

        // org.setCode(orgCode);
        // org.setPlanType("FREE");
        // Organization savedOrg = organizationRepository.save(org);

        User user = new User();
        user.setEmail(request.getEmail().toLowerCase());
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setName(request.getName());
        user.setRole(Role.USER); // The code only lets you join; an owner or admin can raise the role later.
        user.setVerified(true);
        user.setOrganization(organization);

        User savedUser = userRepository.save(user);

        membershipService.join(organization, savedUser.getId(), OrgRole.MEMBER, WorkspaceRole.MEMBER);

        return startSession(savedUser, organization, OrgRole.MEMBER, userAgent);
    }

    @Transactional
    public Session login(LoginRequest request, String userAgent) {
        User user = userRepository.findByEmail(request.getEmail().trim().toLowerCase())
                .orElseThrow(() -> new UnauthorizedException("Invalid email or password"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid email or password");
        }
        // Only now is the password known, so this is the moment to replace a bcrypt or weaker hash.
        if (passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
            user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        }

        return startSession(user, user.getOrganization(), currentRole(user), userAgent);
    }

    /** Continues a session: the refresh token is replaced, and the new access token has the current role. */
    @Transactional(noRollbackFor = UnauthorizedException.class) // see RefreshTokenService.verify
    public Session refresh(String refreshToken, String userAgent) {
        RefreshToken current = refreshTokenService.verify(refreshToken);
        User user = current.getUser();
        OrgRole role = currentRole(user);
        String replacement = refreshTokenService.replace(current, userAgent);
        return session(user, user.getOrganization(), role, current.getFamilyId(), replacement);
    }

    private OrgRole currentRole(User user) {
        return membershipService.orgRoleOf(user.getOrganization().getId(), user.getId())
                .orElseThrow(() -> new ForbiddenException("You are no longer a member of this organization."));
    }

    /** Every login is its own session, so ending one leaves the user's other devices signed in. */
    private Session startSession(User user, Organization organization, OrgRole role, String userAgent) {
        UUID sessionId = UUID.randomUUID();
        String refreshToken = refreshTokenService.issue(user, sessionId, userAgent);
        return session(user, organization, role, sessionId, refreshToken);
    }

    private Session session(User user, Organization organization, OrgRole role, UUID sessionId, String refreshToken) {
        AuthResponse response = AuthResponse.builder()
                .token(tokenService.issueAccessToken(user.getId(), sessionId, organization.getId(), role))
                .userId(user.getId())
                .email(user.getEmail())
                .name(user.getName())
                .role(user.getRole())
                .organizationId(organization.getId())
                .organizationName(organization.getName())
                .build();
        return new Session(response, refreshToken);
    }
}

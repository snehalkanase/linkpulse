package com.linkpulse.identity.service;

import com.linkpulse.identity.dto.AcceptInvitationRequest;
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
import com.linkpulse.tenancy.entity.Invitation;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.service.InvitationService;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.OrganizationService;
import com.linkpulse.tenancy.service.WorkspaceAccess;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationService organizationService;
    private final MembershipService membershipService;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokenService;
    private final InvitationService invitationService;

    /** Checked when the email is unknown, so that the answer takes as long as for a wrong password. */
    private final String nobodysPasswordHash;

    public AuthService(UserRepository userRepository, OrganizationService organizationService,
                       MembershipService membershipService, PasswordEncoder passwordEncoder,
                       TokenService tokenService, RefreshTokenService refreshTokenService,
                       InvitationService invitationService) {
        this.userRepository = userRepository;
        this.organizationService = organizationService;
        this.membershipService = membershipService;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokenService = refreshTokenService;
        this.invitationService = invitationService;
        this.nobodysPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /** Creates the user together with their own organization. Others join it by invitation (ADR-001). */
    @Transactional
    public Session register(RegisterRequest request, String userAgent) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new ConflictException("User with email '" + request.getEmail() + "' already exists.");
        }
        Organization organization = organizationService.create(request.getOrganizationName());

        // ADMIN of their own new organization, never of an existing one
        User savedUser = createUser(request.getEmail().toLowerCase(), request.getName(), request.getPassword(),
                Role.ADMIN, organization);
        membershipService.join(organization, savedUser.getId(), OrgRole.OWNER, WorkspaceRole.ADMIN);

        return startSession(savedUser, organization, OrgRole.OWNER, userAgent);
    }

    /**
     * Someone who has an account must be logged in to it: the link alone must not give anyone access
     * to an existing account. Someone who doesn't gets one, with the email address that was invited.
     *
     * @param callerId   null for someone who isn't logged in
     * @param newAccount only used for someone who isn't logged in; may be null
     */
    @Transactional
    public AcceptedInvitation acceptInvitation(String token, UUID callerId, AcceptInvitationRequest newAccount,
                                               String userAgent) {
        Invitation invitation = invitationService.requireOpen(token);
        Optional<UUID> accountId = userRepository.findByEmail(invitation.getEmail()).map(User::getId);

        if (callerId != null) {
            if (!accountId.equals(Optional.of(callerId))) {
                throw new ForbiddenException("This invitation is for another email address.");
            }
            return new AcceptedInvitation(invitationService.accept(invitation, callerId), null);
        }
        if (accountId.isPresent()) {
            throw new UnauthorizedException("You already have an account. Log in to accept this invitation.");
        }
        if (newAccount == null) {
            throw new BadRequestException("Choose a name and a password for your new account.");
        }
        Organization organization = invitation.getWorkspace().getOrganization();
        User user = createUser(invitation.getEmail(), newAccount.name(), newAccount.password(), Role.USER, organization);
        WorkspaceAccess workspace = invitationService.accept(invitation, user.getId());
        return new AcceptedInvitation(workspace, startSession(user, organization, OrgRole.MEMBER, userAgent));
    }

    private User createUser(String email, String name, String password, Role role, Organization organization) {
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setName(name);
        user.setRole(role);
        user.setVerified(true);
        user.setOrganization(organization);
        return userRepository.save(user);
    }

    @Transactional
    public Session login(LoginRequest request, String userAgent) {
        Optional<User> found = userRepository.findByEmail(request.getEmail().trim().toLowerCase());
        String hash = found.map(User::getPasswordHash).orElse(nobodysPasswordHash);
        boolean passwordMatches = passwordEncoder.matches(request.getPassword(), hash);
        if (found.isEmpty() || !passwordMatches) {
            throw new UnauthorizedException("Invalid email or password");
        }
        User user = found.get();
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
        return membershipService.requireOrgRole(user.getOrganization().getId(), user.getId());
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

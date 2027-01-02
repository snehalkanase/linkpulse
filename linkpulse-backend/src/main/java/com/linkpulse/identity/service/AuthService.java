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
import com.linkpulse.shared.mail.Mailer;
import com.linkpulse.tenancy.entity.Invitation;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.entity.WorkspaceRole;
import com.linkpulse.tenancy.service.InvitationService;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.OrganizationService;
import com.linkpulse.tenancy.service.WorkspaceAccess;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationService organizationService;
    private final MembershipService membershipService;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final RefreshTokenService refreshTokenService;
    private final InvitationService invitationService;
    private final EmailVerificationService emailVerificationService;
    private final TransactionTemplate transaction;

    /** Checked when the email is unknown, so that the answer takes as long as for a wrong password. */
    private final String nobodysPasswordHash;

    public AuthService(UserRepository userRepository, OrganizationService organizationService,
                       MembershipService membershipService, PasswordEncoder passwordEncoder,
                       TokenService tokenService, RefreshTokenService refreshTokenService,
                       InvitationService invitationService, EmailVerificationService emailVerificationService,
                       TransactionTemplate transaction) {
        this.userRepository = userRepository;
        this.organizationService = organizationService;
        this.membershipService = membershipService;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.refreshTokenService = refreshTokenService;
        this.invitationService = invitationService;
        this.emailVerificationService = emailVerificationService;
        this.transaction = transaction;
        this.nobodysPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * Creates the user together with their own organization. Others join it by invitation (ADR-001).
     * The account stays if the verification email can't be sent: the user can ask for another one.
     *
     * <p>Not @Transactional: the email is sent after the account was saved, see {@link Mailer}.
     */
    public Session register(RegisterRequest request, String userAgent) {
        Session session = transaction.execute(status -> createAccount(request, userAgent));
        UUID userId = session.response().getUserId();
        try {
            emailVerificationService.sendLink(userId);
        } catch (MailException e) {
            log.error("Could not send the verification email to user {}", userId, e);
        }
        return session;
    }

    private Session createAccount(RegisterRequest request, String userAgent) {
        String email = request.getEmail().toLowerCase();
        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("User with email '" + email + "' already exists.");
        }
        Organization organization = organizationService.create(request.getOrganizationName());

        // ADMIN of their own new organization, never of an existing one
        User savedUser = createUser(email, request.getName(), request.getPassword(),
                Role.ADMIN, organization, false);
        membershipService.join(organization, savedUser.getId(), OrgRole.OWNER, WorkspaceRole.ADMIN);

        return startSession(savedUser, organization, OrgRole.OWNER, userAgent);
    }

    /**
     * The link was only sent to the invited address, so using it also confirms that address.
     *
     * <p>Someone who has an account must be logged in to it: the link alone must not give anyone access
     * to an existing account. Someone who doesn't gets one, with the email address that was invited.
     *
     * @param callerId   null for someone who isn't logged in
     * @param newAccount only used for someone who isn't logged in; may be null
     */
    @Transactional
    public AcceptedInvitation acceptInvitation(String token, UUID callerId, AcceptInvitationRequest newAccount,
                                               String userAgent) {
        Invitation invitation = invitationService.requireOpen(token);
        Optional<User> account = userRepository.findByEmail(invitation.getEmail());

        if (callerId != null) {
            User user = account.filter(found -> found.getId().equals(callerId)).orElseThrow(() ->
                    new ForbiddenException("This invitation is for another email address."));
            user.setVerified(true);
            return new AcceptedInvitation(invitationService.accept(invitation, callerId), null);
        }
        if (account.isPresent()) {
            throw new UnauthorizedException("You already have an account. Log in to accept this invitation.");
        }
        if (newAccount == null) {
            throw new BadRequestException("Choose a name and a password for your new account.");
        }
        Organization organization = invitation.getWorkspace().getOrganization();
        User user = createUser(invitation.getEmail(), newAccount.name(), newAccount.password(), Role.USER,
                organization, true);
        WorkspaceAccess workspace = invitationService.accept(invitation, user.getId());
        return new AcceptedInvitation(workspace, startSession(user, organization, OrgRole.MEMBER, userAgent));
    }

    private User createUser(String email, String name, String password, Role role, Organization organization,
                            boolean verified) {
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setName(name);
        user.setRole(role);
        user.setVerified(verified);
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
        // If the password was replaced during the check, the new one counts. The lock makes a password
        // reset wait for this session, so that it can end it.
        String latestHash = userRepository.findAndLockPasswordHash(user.getId());
        if (!latestHash.equals(hash) && !passwordEncoder.matches(request.getPassword(), latestHash)) {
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

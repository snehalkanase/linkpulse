package com.linkpulse.identity.service;

import com.linkpulse.identity.dto.MeResponse;
import com.linkpulse.identity.dto.MeResponse.OrganizationInfo;
import com.linkpulse.identity.dto.MeResponse.UserInfo;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.entity.UserToken.Purpose;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.exception.BadRequestException;
import com.linkpulse.shared.exception.UnauthorizedException;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.MembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MeService {

    private final UserRepository userRepository;
    private final MembershipService membershipService;
    private final PasswordEncoder passwordEncoder;
    private final UserTokenService userTokenService;
    private final RefreshTokenService refreshTokenService;

    /** Roles come from the database, so a change shows at once and not only in the next access token. */
    @Transactional(readOnly = true)
    public MeResponse describe(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(MeService::accountGone);
        Organization organization = user.getOrganization();
        OrgRole role = membershipService.requireOrgRole(organization.getId(), userId);

        return new MeResponse(
                new UserInfo(userId, user.getEmail(), user.getName(), user.isVerified()),
                new OrganizationInfo(organization.getId(), organization.getName(), role),
                membershipService.workspacesOf(userId));
    }

    @Transactional
    public MeResponse rename(UUID userId, String name) {
        userRepository.findById(userId).orElseThrow(MeService::accountGone).setName(name);
        return describe(userId);
    }

    /**
     * Ends every other session, because whoever knew the old password may be logged in somewhere, and
     * an open password reset link, because someone else may have asked for it.
     *
     * @param sessionId the one that stays
     */
    @Transactional
    public void changePassword(UUID userId, UUID sessionId, String currentPassword, String newPassword) {
        // Locked first, so that the password can't be replaced between the check and the change.
        User user = userRepository.findAndLockById(userId).orElseThrow(MeService::accountGone);
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            // Not a 401: the web app would take that for a session that has ended.
            throw new BadRequestException("Your current password is not correct.");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        userTokenService.revoke(user, Purpose.RESET_PASSWORD);
        refreshTokenService.endOtherSessions(user, sessionId);
    }

    /** The access token is still valid, but its user was deleted. */
    private static UnauthorizedException accountGone() {
        return new UnauthorizedException("This account no longer exists.");
    }
}

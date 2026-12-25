package com.linkpulse.identity.service;

import com.linkpulse.identity.dto.MeResponse;
import com.linkpulse.identity.dto.MeResponse.OrganizationInfo;
import com.linkpulse.identity.dto.MeResponse.UserInfo;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.exception.UnauthorizedException;
import com.linkpulse.tenancy.entity.OrgRole;
import com.linkpulse.tenancy.entity.Organization;
import com.linkpulse.tenancy.service.MembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MeService {

    private final UserRepository userRepository;
    private final MembershipService membershipService;

    /** Roles come from the database, so a change shows at once and not only in the next access token. */
    @Transactional(readOnly = true)
    public MeResponse describe(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("This account no longer exists."));
        Organization organization = user.getOrganization();
        OrgRole role = membershipService.requireOrgRole(organization.getId(), userId);

        return new MeResponse(
                new UserInfo(userId, user.getEmail(), user.getName()),
                new OrganizationInfo(organization.getId(), organization.getName(), role),
                membershipService.workspacesOf(organization.getId(), userId, role));
    }
}

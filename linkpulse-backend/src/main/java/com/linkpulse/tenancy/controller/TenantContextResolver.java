package com.linkpulse.tenancy.controller;

import com.linkpulse.shared.exception.BadRequestException;
import com.linkpulse.tenancy.service.MembershipService;
import com.linkpulse.tenancy.service.OrgContext;
import com.linkpulse.tenancy.service.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fills in {@link TenantContext} and {@link OrgContext} parameters of controller methods. The user
 * and organization come from the verified access token. The {workspaceId} in the path says which of
 * their workspaces they want or, for endpoints without one, the X-Workspace-Id header.
 */
@Component
@RequiredArgsConstructor
public class TenantContextResolver implements HandlerMethodArgumentResolver, WebMvcConfigurer {

    /** Also allowed for browsers in CorsConfig. */
    public static final String WORKSPACE_HEADER = "X-Workspace-Id";

    static final String WORKSPACE_IN_PATH = "workspaceId";

    private final MembershipService membershipService;

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(this);
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == TenantContext.class || parameter.getParameterType() == OrgContext.class;
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                  NativeWebRequest request, WebDataBinderFactory binderFactory) {
        Jwt accessToken = accessToken();
        UUID userId = UUID.fromString(accessToken.getSubject());
        if (parameter.getParameterType() == OrgContext.class) {
            return membershipService.enterOrganization(UUID.fromString(accessToken.getClaimAsString("org")), userId);
        }
        return membershipService.enterWorkspace(selectedWorkspace(request), userId);
    }

    private static Jwt accessToken() {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken login) {
            return login.getToken();
        }
        throw new AuthenticationCredentialsNotFoundException("No access token"); // becomes a 401
    }

    private static UUID selectedWorkspace(NativeWebRequest request) {
        if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST)
                instanceof Map<?, ?> path && path.get(WORKSPACE_IN_PATH) instanceof String id) {
            return workspaceId(id, "The id in the path");
        }
        String header = request.getHeader(WORKSPACE_HEADER);
        if (header == null || header.isBlank()) {
            throw new BadRequestException("The " + WORKSPACE_HEADER + " header is required.");
        }
        return workspaceId(header.trim(), "The " + WORKSPACE_HEADER + " header");
    }

    private static UUID workspaceId(String value, String source) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(source + " must be a workspace id.");
        }
    }
}

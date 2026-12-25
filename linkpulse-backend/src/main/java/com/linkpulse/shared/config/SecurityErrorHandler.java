package com.linkpulse.shared.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.net.URI;

/**
 * Spring Security's 401 and 403 in the same problem+json format as every other error.
 * GlobalExceptionHandler can't do it: these requests are stopped before they reach a controller.
 */
class SecurityErrorHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final ObjectMapper json;
    private final AuthenticationEntryPoint bearerHeader = new BearerTokenAuthenticationEntryPoint();

    SecurityErrorHandler(ObjectMapper json) {
        this.json = json;
    }

    /** 401: not logged in, or the token is no good. */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        try {
            bearerHeader.commence(request, response, ex); // the standard WWW-Authenticate header
        } catch (ServletException e) {
            throw new IOException(e);
        }
        write(request, response, HttpStatus.UNAUTHORIZED, ex instanceof OAuth2AuthenticationException
                ? "The access token is invalid or has expired."
                : "You need to log in to do this.");
    }

    /** 403: logged in, but not allowed. */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex)
            throws IOException {
        write(request, response, HttpStatus.FORBIDDEN, "You don't have permission to do this.");
    }

    private void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status, String detail)
            throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        json.writeValue(response.getOutputStream(), problem);
    }
}

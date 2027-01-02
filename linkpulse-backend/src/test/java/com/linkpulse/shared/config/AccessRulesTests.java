package com.linkpulse.shared.config;

import com.linkpulse.TestcontainersConfiguration;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Everything needs a login, except what ADR-002 lists as public. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AccessRulesTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping endpoints;

    /** Calls every endpoint the app has, so a new one is checked without anyone thinking of it. */
    @Test
    void onlyThesePublicEndpointsAnswerWithoutALogin() throws Exception {
        List<String> open = new ArrayList<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> endpoint : endpoints.getHandlerMethods().entrySet()) {
            if (!endpoint.getValue().getBeanType().getName().startsWith("com.linkpulse.")) {
                continue; // Spring Boot's /error
            }
            for (var method : endpoint.getKey().getMethodsCondition().getMethods()) {
                for (String path : endpoint.getKey().getPatternValues()) {
                    String url = path.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
                    if (!needsLogin(send(request(HttpMethod.valueOf(method.name()), url)))) {
                        open.add(method + " " + path);
                    }
                }
            }
        }

        assertThat(open).containsExactlyInAnyOrder(
                "GET /{shortCode}",
                "POST /api/v1/auth/register",
                "POST /api/v1/auth/login",
                "POST /api/v1/auth/refresh",
                "POST /api/v1/auth/logout",
                "POST /api/v1/auth/verify-email",
                "POST /api/v1/auth/password-reset",
                "POST /api/v1/auth/password-reset/confirm",
                "POST /api/v1/invitations/{token}/accept");
    }

    /** Link checkers and chat previews often send HEAD instead of GET. */
    @Test
    void shortLinksAlsoAnswerHeadRequests() throws Exception {
        assertThat(send(head("/no-such-code")).getStatus()).isEqualTo(404);
    }

    /** The endpoint itself comes later; load balancers will call it without a login. */
    @Test
    void healthCheckNeedsNoLogin() throws Exception {
        assertThat(send(get("/actuator/health")).getStatus()).isNotEqualTo(401);
        assertThat(needsLogin(send(get("/actuator/env")))).isTrue();
    }

    @Test
    void unknownPathsNeedALogin() throws Exception {
        assertThat(needsLogin(send(get("/api/v2/anything")))).isTrue();
        assertThat(needsLogin(send(post("/no-such-code")))).isTrue();
    }

    /** Otherwise the server's own error page would turn, for example, a 400 into a 401. */
    @Test
    void errorPageNeedsNoLogin() throws Exception {
        assertThat(needsLogin(send(post("/error").with(request -> {
            request.setDispatcherType(DispatcherType.ERROR);
            return request;
        })))).isFalse();
    }

    /** Refresh has a 401 of its own, so the status alone doesn't tell. */
    private static boolean needsLogin(MockHttpServletResponse response) throws Exception {
        return response.getStatus() == 401
                && response.getContentAsString().contains("You need to log in to do this.");
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }
}

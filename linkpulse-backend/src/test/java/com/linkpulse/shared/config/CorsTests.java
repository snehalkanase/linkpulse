package com.linkpulse.shared.config;

import com.linkpulse.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BUG-28: in a browser, only our own web app (APP_BASE_URL) may call the API. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CorsTests {

    private static final String WEB_APP = "http://localhost:3000"; // the default APP_BASE_URL

    @Autowired
    private MockMvc mvc;

    /** Before the real request, the browser asks if the web app may send it. */
    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST", "PUT", "PATCH", "DELETE"})
    void theWebAppMayCallTheApiWithTokenAndCookie(String method) throws Exception {
        mvc.perform(options("/api/v1/links").header("Origin", WEB_APP)
                        .header("Access-Control-Request-Method", method)
                        .header("Access-Control-Request-Headers", "authorization,content-type,x-workspace-id"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", WEB_APP))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString(method)))
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("x-workspace-id")));
    }

    /** Without the header, the web app couldn't tell an expired token from a network error. */
    @Test
    void theWebAppCanReadErrors() throws Exception {
        mvc.perform(get("/api/v1/links").header("Origin", WEB_APP))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", WEB_APP))
                // How long to wait after too many logins; browsers hide it from scripts unless we say so.
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("Retry-After")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example", "http://localhost:3000.evil.example",
            "http://localhost:3001", "https://localhost:3000", "null"})
    void otherOriginsAreRefused(String origin) throws Exception {
        mvc.perform(options("/api/v1/links").header("Origin", origin)
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));

        // 403 and not 400: the request doesn't even get to validation.
        mvc.perform(post("/api/v1/auth/login").header("Origin", origin)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    /** People follow them from any website. */
    @Test
    void shortLinksWorkFromEverywhere() throws Exception {
        mvc.perform(get("/no-such-code").header("Origin", "https://evil.example"))
                .andExpect(status().isNotFound());
    }

    /** Browsers send only scheme, host and port, so a path in APP_BASE_URL must not matter. */
    @ParameterizedTest
    @CsvSource({"https://app.example.com,https://app.example.com", "https://example.com/app/,https://example.com",
            "http://localhost:3000/,http://localhost:3000"})
    void originIsTheBaseUrlWithoutItsPath(String baseUrl, String origin) {
        assertThat(new AppProperties(baseUrl, "http://localhost", null).webOrigin()).isEqualTo(origin);
    }
}

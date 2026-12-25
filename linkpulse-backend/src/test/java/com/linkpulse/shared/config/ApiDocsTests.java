package com.linkpulse.shared.config;

import com.linkpulse.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BUG-27: Swagger UI and the OpenAPI description exist in the dev profile only. No database needed.
 *
 * <p>MockMvc is a method parameter, because a field here would belong to an app without either profile.
 */
@SpringBootTest(classes = ApiDocsTests.App.class)
@AutoConfigureMockMvc
class ApiDocsTests {

    /** Deliberately without @Configuration: the main app would find it and lose its database too. */
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class, HibernateJpaAutoConfiguration.class, FlywayAutoConfiguration.class})
    @Import({SecurityConfig.class, GlobalExceptionHandler.class})
    static class App {
    }

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Nested
    @ActiveProfiles("dev")
    class InDev {

        @Test
        void docsAreOpen(@Autowired MockMvc mvc) throws Exception {
            mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andExpect(jsonPath("$.openapi").exists());
            mvc.perform(get("/v3/api-docs/swagger-config")).andExpect(status().isOk());
            mvc.perform(get("/swagger-ui.html")).andExpect(status().isFound());
            mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
        }
    }

    @Nested
    @ActiveProfiles("prod")
    class InProd {

        /** Not even for someone who is logged in. */
        @ParameterizedTest
        @ValueSource(strings = {"/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config",
                "/swagger-ui.html", "/swagger-ui/index.html"})
        void docsDoNotExist(String path, @Autowired MockMvc mvc) throws Exception {
            mvc.perform(get(path).with(jwt())).andExpect(status().isNotFound());
        }
    }
}

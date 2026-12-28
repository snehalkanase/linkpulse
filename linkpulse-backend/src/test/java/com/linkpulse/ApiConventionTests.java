package com.linkpulse;

import jakarta.persistence.Entity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.ResolvableType;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Arrays;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Rules for every endpoint, including the ones that are added later. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ApiConventionTests {

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    /** An entity lets clients set and see every column (BUG-05). */
    @Test
    void noEndpointTakesOrReturnsAnEntity() {
        assertThat(ourEndpoints()).isNotEmpty().allSatisfy(endpoint ->
                assertThat(typesIn(endpoint)).as(endpoint.toString())
                        .noneMatch(type -> type.isAnnotationPresent(Entity.class)));
    }

    /** BUG-07. Short links are the only addresses that are not part of the API. */
    @Test
    void everyApiPathIsVersioned() {
        assertThat(mappings.getHandlerMethods().entrySet().stream()
                .filter(mapping -> isOurs(mapping.getValue()))
                .flatMap(mapping -> mapping.getKey().getPatternValues().stream())
                .filter(path -> !path.startsWith("/api/v1/")))
                .containsExactly("/{shortCode}");
    }

    private Stream<HandlerMethod> ourEndpoints() {
        return mappings.getHandlerMethods().values().stream().filter(ApiConventionTests::isOurs);
    }

    private static boolean isOurs(HandlerMethod endpoint) {
        return endpoint.getBeanType().getName().startsWith("com.linkpulse."); // the other is Spring Boot's /error
    }

    private static Stream<Class<?>> typesIn(HandlerMethod endpoint) {
        var method = endpoint.getMethod();
        return Stream.concat(
                Stream.of(ResolvableType.forMethodReturnType(method)),
                IntStream.range(0, method.getParameterCount())
                        .mapToObj(i -> ResolvableType.forMethodParameter(method, i)))
                .flatMap(ApiConventionTests::typesIn);
    }

    /** For example ResponseEntity, List and Organization in ResponseEntity&lt;List&lt;Organization&gt;&gt;. */
    private static Stream<Class<?>> typesIn(ResolvableType type) {
        return Stream.concat(Stream.of(type.toClass()),
                Arrays.stream(type.getGenerics()).flatMap(ApiConventionTests::typesIn));
    }
}

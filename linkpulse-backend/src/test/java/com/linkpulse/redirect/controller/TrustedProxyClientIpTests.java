package com.linkpulse.redirect.controller;

import com.linkpulse.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Requests come from 127.0.0.1, which Tomcat trusts as a proxy by default
 * (like a load balancer on a private network), so X-Forwarded-For is used.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class TrustedProxyClientIpTests extends ClientIpTestSupport {

    @Test
    void usesTheClientAddressAddedByTheProxy() throws Exception {
        assertThat(clickAndReadStoredIp("198.51.100.7")).isEqualTo("198.51.100.7");
    }

    /** The left-hand values came from the client itself and cannot be trusted; the proxy appended the last one. */
    @Test
    void ignoresAddressesTheClientPutInTheHeaderItself() throws Exception {
        assertThat(clickAndReadStoredIp("6.6.6.6, 198.51.100.7")).isEqualTo("198.51.100.7");
    }

    /** A header longer than the 45-character column used to make the insert fail with a 400. */
    @Test
    void longForwardedChainStillRedirects() throws Exception {
        String chain = "203.0.113.1, 203.0.113.2, 203.0.113.3, 203.0.113.4, 198.51.100.9";

        assertThat(clickAndReadStoredIp(chain)).isEqualTo("198.51.100.9");
    }

    @Test
    void withoutTheHeaderUsesTheConnectionAddress() throws Exception {
        assertThat(clickAndReadStoredIp(null)).isEqualTo("127.0.0.1");
    }
}

package com.linkpulse.redirect.controller;

import com.linkpulse.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;

/** Only 10.9.9.9 is a trusted proxy here, so a request from 127.0.0.1 is a client talking to us directly. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.tomcat.remoteip.internal-proxies=10\\.9\\.9\\.9")
@Import(TestcontainersConfiguration.class)
class UntrustedClientIpTests extends ClientIpTestSupport {

    @Test
    void ignoresForwardedForFromAnUntrustedClient() throws Exception {
        assertThat(clickAndReadStoredIp("6.6.6.6")).isEqualTo("127.0.0.1");
    }

    @Test
    void longHeaderFromAnUntrustedClientStillRedirects() throws Exception {
        assertThat(clickAndReadStoredIp("6.6.6.6, ".repeat(10) + "6.6.6.6")).isEqualTo("127.0.0.1");
    }
}

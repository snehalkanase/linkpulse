package com.linkpulse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Boots the whole app against Postgres: migrations apply and the schema validates against the entities. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LinkpulseBackendApplicationTests {

	@Test
	void contextLoads() {
	}

}

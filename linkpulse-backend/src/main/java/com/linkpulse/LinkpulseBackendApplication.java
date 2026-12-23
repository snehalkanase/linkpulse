package com.linkpulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

// Users come from our own table; without the exclude, Spring Boot adds a user with a generated password.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class LinkpulseBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(LinkpulseBackendApplication.class, args);
	}

}

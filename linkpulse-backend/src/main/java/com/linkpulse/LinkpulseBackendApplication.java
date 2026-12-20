package com.linkpulse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class LinkpulseBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(LinkpulseBackendApplication.class, args);
	}

}

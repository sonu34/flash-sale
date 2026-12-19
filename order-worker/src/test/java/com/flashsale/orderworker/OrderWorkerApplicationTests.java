package com.flashsale.orderworker;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@WorkerIntegrationTest
class OrderWorkerApplicationTests {

	@Autowired TestRestTemplate http;
	@Autowired ApplicationContext context;

	@Test
	void contextLoads() {
		// Flyway migrates and Hibernate validates every entity against the schema.
	}

	@Test
	void onlyActuatorHealthIsServed() {
		assertThat(http.getForEntity("/actuator/health", String.class))
				.satisfies(r -> assertThat(r.getStatusCode().value()).isEqualTo(200))
				.satisfies(r -> assertThat(r.getBody()).contains("\"status\":\"UP\""));
		assertThat(http.getForEntity("/actuator/health/liveness", String.class).getStatusCode().value()).isEqualTo(200);

		for (String path : new String[] {"/actuator/info", "/actuator/env", "/actuator/beans", "/api/orders/1"}) {
			assertThat(http.getForEntity(path, String.class).getStatusCode().value()).as(path).isEqualTo(404);
		}
	}

	@Test
	void moduleDefinesNoControllers() {
		assertThat(Stream.concat(
						context.getBeansWithAnnotation(RestController.class).values().stream(),
						context.getBeansWithAnnotation(Controller.class).values().stream())
				.map(bean -> bean.getClass().getName())
				.filter(name -> name.startsWith("com.flashsale")))
				.isEmpty();
	}
}

package com.flashsale.orderworker;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.kafka.KafkaContainer;

/** Static, so every test class in the JVM shares one MySQL, Redis and Kafka. */
public final class SharedContainers {

	@ServiceConnection
	public static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");

	@ServiceConnection(name = "redis")
	public static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

	@ServiceConnection
	public static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.0");

	private SharedContainers() {
	}
}

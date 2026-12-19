package com.flashsale.saleapi;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Containers as static fields (imported with @ImportTestcontainers), so every test
 * context in the JVM shares one MySQL, one Redis and one Kafka instead of starting
 * a fresh set per context.
 */
public final class TestcontainersConfiguration {

	@ServiceConnection
	public static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");

	@ServiceConnection(name = "redis")
	public static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

	@ServiceConnection
	public static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.8.0");

	private TestcontainersConfiguration() {
	}
}

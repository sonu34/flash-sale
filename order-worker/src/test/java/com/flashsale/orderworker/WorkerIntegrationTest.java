package com.flashsale.orderworker;

import com.flashsale.orderworker.payment.PaymentService;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The whole worker (Kafka listener included) against MySQL, Redis and Kafka.
 * Every test class uses exactly this, so they all share one Spring context and
 * one set of listeners.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
		// Fast backoff so retry-then-DLT tests take well under a second.
		"flashsale.worker.retry.initial-interval=50ms",
		"flashsale.worker.retry.max-interval=200ms",
})
@ImportTestcontainers(SharedContainers.class)
@Import(WorkerIntegrationTest.Payments.class)
public @interface WorkerIntegrationTest {

	@TestConfiguration(proxyBeanMethods = false)
	class Payments {
		@Bean
		@Primary
		ScriptedPaymentService scriptedPaymentService() {
			return new ScriptedPaymentService();
		}
	}
}

package com.flashsale.saleapi.buy;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.saleapi.IntegrationTest;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A real (unreachable) Kafka producer, so the publish genuinely fails. */
@IntegrationTest
@Import(BuyKafkaFailureTest.UnreachableKafka.class)
class BuyKafkaFailureTest {

	@TestConfiguration(proxyBeanMethods = false)
	static class UnreachableKafka {
		/** Replaces Boot's KafkaTemplate: nothing listens on port 1, and metadata waits only 1s. */
		@Bean
		KafkaTemplate<String, OrderCreatedEvent> unreachableKafkaTemplate() {
			return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
					ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:1",
					ProducerConfig.MAX_BLOCK_MS_CONFIG, 1000,
					ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
					ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class)));
		}
	}

	@Autowired MockMvc mvc;
	@Autowired StringRedisTemplate redis;

	@BeforeEach
	void flush() {
		redis.getConnectionFactory().getConnection().serverCommands().flushAll();
	}

	@Test
	void failedPublishReturns503AndPutsEverythingBack() throws Exception {
		redis.opsForValue().set("sale:30:stock", "5");

		mvc.perform(post("/api/sales/30/buy").header("X-User-Id", "nina").header("Idempotency-Key", "key-nina"))
				.andExpect(status().isServiceUnavailable())
				.andExpect(header().string("Retry-After", "1"))
				.andExpect(jsonPath("$.code").value("ORDER_NOT_PLACED"));

		assertThat(redis.opsForValue().get("sale:30:stock")).isEqualTo("5");          // stock restored
		assertThat(redis.opsForSet().isMember("sale:30:buyers", "nina")).isFalse();     // may buy again
		assertThat(redis.hasKey("idem:key-nina")).isFalse();                           // retry is a fresh attempt

		// The client's retry (same key) is not mistaken for a replay or "already bought".
		mvc.perform(post("/api/sales/30/buy").header("X-User-Id", "nina").header("Idempotency-Key", "key-nina"))
				.andExpect(status().isServiceUnavailable());
		assertThat(redis.opsForValue().get("sale:30:stock")).isEqualTo("5");
	}
}

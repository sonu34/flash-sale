package com.flashsale.saleapi.buy;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.saleapi.TestcontainersConfiguration;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Reads the "orders" topic from the beginning, the way order-worker will. */
final class OrderEventsProbe {

	private OrderEventsProbe() {
	}

	/** All records matching {@code filter}, polling until {@code expected} are seen or the timeout ends. */
	static List<ConsumerRecord<String, OrderCreatedEvent>> read(
			Predicate<OrderCreatedEvent> filter, int expected, Duration timeout) {
		Map<String, Object> config = Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, TestcontainersConfiguration.KAFKA.getBootstrapServers(),
				ConsumerConfig.GROUP_ID_CONFIG, "probe-" + UUID.randomUUID(),
				ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
		JsonDeserializer<OrderCreatedEvent> values = new JsonDeserializer<>(OrderCreatedEvent.class, false);
		List<ConsumerRecord<String, OrderCreatedEvent>> found = new ArrayList<>();
		try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), values)) {
			consumer.subscribe(List.of("orders"));
			long deadline = System.nanoTime() + timeout.toNanos();
			while (found.size() < expected && System.nanoTime() < deadline) {
				for (ConsumerRecord<String, OrderCreatedEvent> r : consumer.poll(Duration.ofMillis(200))) {
					if (filter.test(r.value())) {
						found.add(r);
					}
				}
			}
		}
		return found;
	}
}

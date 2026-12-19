package com.flashsale.orderworker;

import com.flashsale.common.event.OrderCreatedEvent;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.awaitility.Awaitility.await;

/** Produces like sale-api does, and inspects the consumer group and the DLT. */
public final class KafkaTestSupport {

	private KafkaTestSupport() {
	}

	private static String bootstrap() {
		return SharedContainers.KAFKA.getBootstrapServers();
	}

	/** Same serializers as sale-api's producer; key = saleId. */
	public static void send(OrderCreatedEvent event) {
		try (var producer = new KafkaProducer<String, OrderCreatedEvent>(
				Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap()),
				new StringSerializer(), new JsonSerializer<>())) {
			producer.send(new ProducerRecord<>("orders", Long.toString(event.saleId()), event)).get();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	public static void sendRaw(String key, String value) {
		try (var producer = new KafkaProducer<String, byte[]>(
				Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap()),
				new StringSerializer(), new ByteArraySerializer())) {
			producer.send(new ProducerRecord<>("orders", key, value.getBytes(StandardCharsets.UTF_8))).get();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	/** Waits until the worker's group has committed (acked) every record on "orders". */
	public static void awaitAllAcked() {
		await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(100)).until(() -> {
			try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap()))) {
				List<TopicPartition> partitions = admin.describeTopics(List.of("orders")).allTopicNames().get()
						.get("orders").partitions().stream()
						.map(p -> new TopicPartition("orders", p.partition())).toList();
				Map<TopicPartition, Long> end = admin.listOffsets(partitions.stream()
								.collect(Collectors.toMap(Function.identity(), tp -> OffsetSpec.latest())))
						.all().get().entrySet().stream()
						.collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().offset()));
				Map<TopicPartition, OffsetAndMetadata> committed =
						admin.listConsumerGroupOffsets("order-worker").partitionsToOffsetAndMetadata().get();
				return end.entrySet().stream().allMatch(e -> e.getValue() == 0
						|| (committed.get(e.getKey()) != null && committed.get(e.getKey()).offset() >= e.getValue()));
			}
		});
	}

	/** DLT records whose value matches, read from the beginning. */
	public static List<ConsumerRecord<String, String>> readDlt(Predicate<String> valueFilter, int expected) {
		Map<String, Object> config = Map.of(
				ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap(),
				ConsumerConfig.GROUP_ID_CONFIG, "dlt-probe-" + UUID.randomUUID(),
				ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
		List<ConsumerRecord<String, String>> found = new ArrayList<>();
		try (var consumer = new KafkaConsumer<>(config, new StringDeserializer(), new StringDeserializer())) {
			consumer.subscribe(List.of("orders.DLT"));
			long deadline = System.nanoTime() + Duration.ofSeconds(expected == 0 ? 2 : 10).toNanos();
			while ((expected == 0 || found.size() < expected) && System.nanoTime() < deadline) {
				for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(200))) {
					if (r.value() != null && valueFilter.test(r.value())) {
						found.add(r);
					}
				}
			}
		}
		return found;
	}
}

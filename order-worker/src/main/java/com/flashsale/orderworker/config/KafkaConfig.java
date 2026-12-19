package com.flashsale.orderworker.config;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.orderworker.consumer.InvalidOrderEventException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.Map;

@Configuration
@EnableConfigurationProperties(WorkerProperties.class)
public class KafkaConfig {

	/** Same layout as sale-api declares; whichever service starts first creates it. */
	@Bean
	NewTopic ordersTopic(WorkerProperties props) {
		return TopicBuilder.name(props.ordersTopic()).partitions(6).replicas(1).build();
	}

	@Bean
	NewTopic ordersDeadLetterTopic(WorkerProperties props) {
		return TopicBuilder.name(props.dltTopic()).partitions(6).replicas(1).build();
	}

	/**
	 * Publishes to the DLT. Values are either the parsed event or, when JSON parsing
	 * failed, the original raw bytes, so the serializer is chosen by value type.
	 */
	@Bean
	KafkaTemplate<Object, Object> deadLetterTemplate(ProducerFactory<Object, Object> bootProducerFactory) {
		// Derived from Boot's factory so it shares its connection settings (bootstrap servers,
		// acks, idempotence); only the serializers differ.
		var factory = (DefaultKafkaProducerFactory<Object, Object>)
				bootProducerFactory.copyWithConfigurationOverride(Map.of());
		Map<Class<?>, Serializer<?>> byType = Map.of(
				byte[].class, new ByteArraySerializer(),
				OrderCreatedEvent.class, new JsonSerializer<>());
		factory.setKeySerializer((Serializer) new StringSerializer());
		factory.setValueSerializer(new DelegatingByTypeSerializer(byType));
		return new KafkaTemplate<>(factory);
	}

	/**
	 * Retries a failed record with exponential backoff, then publishes it to the DLT
	 * and commits its offset so the partition moves on. Picked up by Boot's listener
	 * container factory.
	 */
	@Bean
	DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> deadLetterTemplate, WorkerProperties props) {
		// Partition -1: let Kafka pick by key, so the DLT needn't mirror the source partitions.
		DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(deadLetterTemplate,
				(record, ex) -> new TopicPartition(props.dltTopic(), -1));

		WorkerProperties.Retry retry = props.retry();
		ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(retry.maxRetries());
		backOff.setInitialInterval(retry.initialInterval().toMillis());
		backOff.setMultiplier(retry.multiplier());
		backOff.setMaxInterval(retry.maxInterval().toMillis());

		DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
		// Retrying cannot fix a malformed event (deserialization errors are already non-retryable).
		handler.addNotRetryableExceptions(InvalidOrderEventException.class);
		handler.setCommitRecovered(true); // needs ack-mode MANUAL_IMMEDIATE
		return handler;
	}
}

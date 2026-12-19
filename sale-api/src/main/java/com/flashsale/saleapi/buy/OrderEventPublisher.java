package com.flashsale.saleapi.buy;

import com.flashsale.common.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
@RequiredArgsConstructor
public class OrderEventPublisher {

	private final KafkaTemplate<String, OrderCreatedEvent> kafka;
	private final BuyProperties properties;

	/**
	 * Publishes and waits for the broker ack (acks=all), keyed by sale id so all
	 * orders of a sale land on one partition, in order.
	 *
	 * @throws OrderPublishException if the event was not acknowledged in time
	 */
	public void publish(OrderCreatedEvent event) {
		try {
			kafka.send(properties.ordersTopic(), Long.toString(event.saleId()), event)
					.get(properties.publishTimeout().toMillis(), TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new OrderPublishException(e);
		} catch (ExecutionException | TimeoutException | RuntimeException e) {
			throw new OrderPublishException(e);
		}
	}

	public static class OrderPublishException extends RuntimeException {
		OrderPublishException(Throwable cause) {
			super("Failed to publish OrderCreatedEvent", cause);
		}
	}
}

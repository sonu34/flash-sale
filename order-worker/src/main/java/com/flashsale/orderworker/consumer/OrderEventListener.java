package com.flashsale.orderworker.consumer;

import com.flashsale.common.event.OrderCreatedEvent;
import com.flashsale.orderworker.service.OrderProcessor;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OrderEventListener {

	private final OrderProcessor orderProcessor;

	/**
	 * Acks only after {@link OrderProcessor#process} returns, i.e. after its DB
	 * transactions have committed. Any exception skips the ack and goes to the
	 * error handler (retry with backoff, then orders.DLT).
	 */
	@KafkaListener(topics = "${flashsale.worker.orders-topic}")
	public void onOrderCreated(OrderCreatedEvent event, Acknowledgment ack) {
		orderProcessor.process(event);
		ack.acknowledge();
	}
}

package com.flashsale.saleapi.buy;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
@EnableConfigurationProperties(BuyProperties.class)
public class KafkaTopicConfig {

	/** Created at startup if missing. Partitions cap how many order-workers can consume in parallel. */
	@Bean
	NewTopic ordersTopic(BuyProperties properties) {
		return TopicBuilder.name(properties.ordersTopic()).partitions(6).replicas(1).build();
	}
}

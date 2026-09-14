package com.ordermesh.orderservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaConfig {

    // Topics published by Order Service
    @Bean public NewTopic orderCreated()   { return TopicBuilder.name("order.created").partitions(3).replicas(1).build(); }
    @Bean public NewTopic orderConfirmed() { return TopicBuilder.name("order.confirmed").partitions(3).replicas(1).build(); }
    @Bean public NewTopic orderCancelled() { return TopicBuilder.name("order.cancelled").partitions(3).replicas(1).build(); }
    @Bean public NewTopic orderUpdated()   { return TopicBuilder.name("order.updated").partitions(3).replicas(1).build(); }
    @Bean public NewTopic orderEvents()    { return TopicBuilder.name("order.events").partitions(3).replicas(1).build(); }

    // DLQ topics
    @Bean public NewTopic paymentDlq()     { return TopicBuilder.name("payment.events.dlq").partitions(1).replicas(1).build(); }
    @Bean public NewTopic inventoryDlq()   { return TopicBuilder.name("inventory.events.dlq").partitions(1).replicas(1).build(); }

    // Downstream topics (created here for convenience; each service also declares them)
    @Bean public NewTopic paymentEvents()    { return TopicBuilder.name("payment.events").partitions(3).replicas(1).build(); }
    @Bean public NewTopic inventoryEvents()  { return TopicBuilder.name("inventory.events").partitions(3).replicas(1).build(); }
    @Bean public NewTopic shippingEvents()   { return TopicBuilder.name("shipping.events").partitions(3).replicas(1).build(); }
    @Bean public NewTopic notifyEvents()     { return TopicBuilder.name("notification.events").partitions(3).replicas(1).build(); }
    @Bean public NewTopic analyticsEvents()  { return TopicBuilder.name("analytics.events").partitions(3).replicas(1).build(); }
}

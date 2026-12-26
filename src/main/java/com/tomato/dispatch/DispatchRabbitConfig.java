
package com.tomato.dispatch;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DispatchRabbitConfig {

    public static final String DISPATCH_QUEUE = "dispatch.queue";
    public static final String DISPATCH_EXCHANGE = "dispatch.exchange";
    public static final String DISPATCH_ROUTING_KEY = "dispatch.order.ready";

    @Bean
    public Queue dispatchQueue() {
        return new Queue(DISPATCH_QUEUE, true);
    }

    @Bean
    public TopicExchange dispatchExchange() {
        return new TopicExchange(DISPATCH_EXCHANGE);
    }

    @Bean
    public Binding dispatchBinding(
            Queue dispatchQueue,
            TopicExchange dispatchExchange
    ) {
        return BindingBuilder
                .bind(dispatchQueue)
                .to(dispatchExchange)
                .with(DISPATCH_ROUTING_KEY);
    }
}

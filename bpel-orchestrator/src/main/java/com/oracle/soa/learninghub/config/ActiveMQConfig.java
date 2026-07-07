package com.oracle.soa.learninghub.config;

import org.apache.activemq.command.ActiveMQQueue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jms.support.converter.MappingJackson2MessageConverter;
import org.springframework.jms.support.converter.MessageConverter;
import org.springframework.jms.support.converter.MessageType;

import javax.jms.Queue;

@Configuration
public class ActiveMQConfig {

    public static final String NOTIFICATION_QUEUE = "OrderNotificationQueue";
    public static final String AUDIT_QUEUE = "OrderAuditQueue";

    @Bean
    public Queue notificationQueue() {
        return new ActiveMQQueue(NOTIFICATION_QUEUE);
    }

    @Bean
    public Queue auditQueue() {
        return new ActiveMQQueue(AUDIT_QUEUE);
    }

    @Bean
    public MessageConverter jacksonJmsMessageConverter() {
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setTargetType(MessageType.TEXT);
        converter.setTypeIdPropertyName("_type");
        return converter;
    }
}

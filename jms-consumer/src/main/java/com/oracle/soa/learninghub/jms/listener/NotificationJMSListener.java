package com.oracle.soa.learninghub.jms.listener;

import com.oracle.soa.learninghub.jms.config.ActiveMQConfig;
import com.oracle.soa.learninghub.logger.DistributedLoggerClient;
import com.oracle.soa.learninghub.model.OrderModel.NotificationMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class NotificationJMSListener {

    @Autowired
    private DistributedLoggerClient logManager;

    @JmsListener(destination = ActiveMQConfig.NOTIFICATION_QUEUE)
    public void receiveNotification(NotificationMessage message) {
        log.info("JMS Queue Listener: Dequeued message for Order={}", message.getOrderId());
        logManager.log("JMS Broker (ActiveMQ)", "INFO", "JMS Queue: Message dequeued by subscriber [ActiveMQ-JMS-Consumer-Thread]");

        try {
            Thread.sleep(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        logManager.log("JMS Consumer (ActiveMQ)", "INFO", 
            "Asynchronous notification received: Order " + message.getOrderId() + 
            " is processed. Sending email alert to Customer: " + message.getCustomerId()
        );
    }
}

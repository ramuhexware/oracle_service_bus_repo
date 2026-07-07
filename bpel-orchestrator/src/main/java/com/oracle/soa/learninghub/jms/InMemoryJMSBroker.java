package com.oracle.soa.learninghub.jms;

import com.oracle.soa.learninghub.logger.SimulationLogManager;
import com.oracle.soa.learninghub.model.OrderModel.NotificationMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

@Slf4j
@Component
public class InMemoryJMSBroker {

    @Autowired
    private SimulationLogManager logManager;

    private final BlockingQueue<NotificationMessage> queue = new LinkedBlockingQueue<>();
    private Thread consumerThread;
    private volatile boolean running = true;

    @PostConstruct
    public void startBroker() {
        consumerThread = new Thread(() -> {
            log.info("InMemory JMS Broker background consumer started.");
            while (running) {
                try {
                    NotificationMessage msg = queue.take();
                    logManager.log("JMS Broker (InMemory)", "INFO", "JMS Queue: Message dequeued by subscriber [InMemory-JMS-Consumer-Thread]");
                    
                    // Simulate network transit/processing delay
                    Thread.sleep(1500);

                    logManager.log("JMS Consumer (InMemory)", "INFO", 
                        "Asynchronous notification received: Order " + msg.getOrderId() + 
                        " is processed. Sending email alert to Customer: " + msg.getCustomerId()
                    );
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.error("Error in InMemory JMS Consumer thread: {}", e.getMessage());
                }
            }
        }, "InMemory-JMS-Consumer-Thread");
        consumerThread.setDaemon(true);
        consumerThread.start();
    }

    public void publish(NotificationMessage message) {
        logManager.log("JMS Broker (InMemory)", "INFO", "JMS Queue: Publishing event message to 'OrderNotificationQueue'...");
        queue.add(message);
    }

    @PreDestroy
    public void stopBroker() {
        running = false;
        if (consumerThread != null) {
            consumerThread.interrupt();
        }
    }
}

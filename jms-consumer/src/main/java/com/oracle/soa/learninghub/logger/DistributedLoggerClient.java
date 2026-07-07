package com.oracle.soa.learninghub.logger;

import com.oracle.soa.learninghub.model.OrderModel.SimulationLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Component
public class DistributedLoggerClient {

    private final RestTemplate restTemplate = new RestTemplate();

    @Value("${bpel.logger.url:http://localhost:8082/api/order/logs/add}")
    private String logUrl;

    public void log(String source, String severity, String message, String payload) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
        SimulationLog logEntry = SimulationLog.builder()
                .timestamp(timestamp)
                .source(source)
                .severity(severity)
                .message(message)
                .payload(payload)
                .build();
        try {
            restTemplate.postForLocation(logUrl, logEntry);
        } catch (Exception ex) {
            System.err.println("[" + source + "][" + severity + "] " + message + " (Central log post failed: " + ex.getMessage() + ")");
        }
    }

    public void log(String source, String severity, String message) {
        log(source, severity, message, "");
    }
}

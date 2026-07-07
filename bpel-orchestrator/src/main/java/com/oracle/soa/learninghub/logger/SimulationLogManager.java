package com.oracle.soa.learninghub.logger;

import com.oracle.soa.learninghub.model.OrderModel.SimulationLog;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class SimulationLogManager {

    private final List<SimulationLog> logs = Collections.synchronizedList(new ArrayList<>());

    public synchronized void addLog(SimulationLog logEntry) {
        logs.add(logEntry);
    }

    public synchronized void log(String source, String severity, String message, String payload) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
        logs.add(SimulationLog.builder()
                .timestamp(timestamp)
                .source(source)
                .severity(severity)
                .message(message)
                .payload(payload)
                .build());
    }

    public synchronized void log(String source, String severity, String message) {
        log(source, severity, message, "");
    }

    public synchronized List<SimulationLog> getLogs() {
        return new ArrayList<>(logs);
    }

    public synchronized void clear() {
        logs.clear();
    }
}

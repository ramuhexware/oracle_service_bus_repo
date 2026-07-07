package com.oracle.soa.learninghub.bpel;

import com.oracle.soa.learninghub.config.ActiveMQConfig;
import com.oracle.soa.learninghub.logger.SimulationLogManager;
import com.oracle.soa.learninghub.model.OrderModel.*;
import com.oracle.soa.learninghub.connector.SoapOSBConnector;
import com.oracle.soa.learninghub.jms.InMemoryJMSBroker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.ResponseEntity;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@RestController
@RequestMapping("/api/order")
@CrossOrigin(origins = "*")
public class OrderBPELProcess {

    @Autowired
    private SimulationLogManager logManager;

    @Autowired
    private SoapOSBConnector soapOSBConnector;

    @Autowired
    private JmsTemplate jmsTemplate;

    @Autowired
    private InMemoryJMSBroker inMemoryJmsBroker;

    private final RestTemplate restTemplate;

    @Value("${legacy.backend.port:8080}")
    private String legacyPort;

    private final Map<String, OrderRequest> activeInstances = new ConcurrentHashMap<>();
    private final Map<String, OrderResponse> completedInstances = new ConcurrentHashMap<>();

    public OrderBPELProcess(RestTemplateBuilder restTemplateBuilder) {
        this.restTemplate = restTemplateBuilder.build();
    }

    // ─── BPEL PROCESS ENTRYPOINT: <receive> Activity ──────────────────────────
    @PostMapping("/submit")
    public ResponseEntity<OrderResponse> submitOrder(@RequestBody OrderRequest request) {
        String processId = "BPEL-ID-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        request.setOrderId(processId);

        activeInstances.put(processId, request);

        logManager.log("BPEL Engine", "INFO", "BPEL Process Instance created: " + processId + " (Status: RUNNING)");
        logManager.log("BPEL Engine", "INFO", "BPEL Activity '<receive>': Order received for Customer: " + request.getCustomerId() + " (Item: " + request.getItemId() + ")");

        // 1. BPEL: <assign> Activity
        BigDecimal qty = BigDecimal.valueOf(request.getQuantity());
        BigDecimal price = request.getUnitPrice();
        BigDecimal totalAmount = price.multiply(qty);
        logManager.log("BPEL Engine", "INFO", "BPEL Activity '<assign>': Formulated Order details. Quantity=" + qty + ", Unit Price=" + price + ", Calculated Total=" + totalAmount);

        // 2. BPEL: <invoke> Inventory Partner Link (Virtualised via OSB Proxy)
        logManager.log("BPEL Engine", "INFO", "BPEL Activity '<invoke>': Querying Inventory Service for item stock...");
        
        InventoryRequest invRequest = InventoryRequest.builder()
                .itemId(request.getItemId())
                .quantityRequested(request.getQuantity())
                .build();

        String inventoryUrl = "http://localhost:" + legacyPort + "/api/legacy/inventory/check";
        try {
            InventoryResponse invResponse = restTemplate.postForObject(inventoryUrl, invRequest, InventoryResponse.class);
            logManager.log("BPEL Engine", "INFO", "BPEL Activity '<receive>': Inventory Service check response: inStock=" + invResponse.isInStock());

            if (!invResponse.isInStock()) {
                logManager.log("BPEL Engine", "ERROR", "BPEL Exception: Requested quantity unavailable. Raising '<throw>' Activity: 'bpel:OutOfStockFault'.");
                throw new OutOfStockFault("Product " + request.getItemId() + " is out of stock!");
            }
        } catch (OutOfStockFault fault) {
            // BPEL: <catch> OutOfStockFault Block
            logManager.log("BPEL Engine", "ERROR", "BPEL Fault Catch: Caught 'bpel:OutOfStockFault'. Replying with failure.");
            OrderResponse failureResponse = OrderResponse.builder()
                    .orderId(processId)
                    .status("FAILED")
                    .message("OutOfStockFault: " + fault.getMessage())
                    .totalAmount(totalAmount)
                    .bpelProcessId(processId)
                    .approvalFlowPath("CLIENT -> BPEL_RECEIVE -> OSB_INVENTORY [FAULT] -> BPEL_FAULT_REPLY")
                    .build();
            completedInstances.put(processId, failureResponse);
            activeInstances.remove(processId);
            return ResponseEntity.ok(failureResponse);
        }

        // 3. BPEL: <invoke> Payment Partner Link (Invoking OSB Proxy via SOAP)
        logManager.log("BPEL Engine", "INFO", "BPEL Activity '<invoke>': Initiating synchronous SOAP Web Service call to Virtual OSB Proxy endpoint...");
        
        PaymentResponse payResponse;
        try {
            // A. Manual DOM SOAP approach (Simulated OSB XML Pipeline)
            payResponse = soapOSBConnector.callOsbPaymentService(
                    processId, 
                    request.getCustomerId(), 
                    request.getCardNumber(), 
                    request.getCardHolder(), 
                    totalAmount
            );
            logManager.log("BPEL Engine", "INFO", "BPEL Activity '<receive>': SOAP response received from OSB Payment Proxy.");

            // B. JAX-WS dynamic WSDL Client approach (The SOAP Way / wsimport simulation)
            logManager.log("BPEL Engine", "INFO", "JAX-WS standard client: Resolving dynamic WSDL contract at http://localhost:8085/api/osb/payment?wsdl...");
            try {
                String jaxwsWsdl = "http://localhost:8085/api/osb/payment?wsdl";
                String jaxwsStatus = com.oracle.soa.learninghub.connector.SoapConsumer.invokeSoapService(
                        jaxwsWsdl,
                        processId,
                        request.getCustomerId(),
                        request.getCardNumber(),
                        request.getCardHolder(),
                        totalAmount
                );
                logManager.log("BPEL Engine", "INFO", "JAX-WS client execution SUCCESS. Service returned transaction status: " + jaxwsStatus);
            } catch (Exception ex) {
                log.warn("JAX-WS WSDL client invocation failed: {}", ex.getMessage());
                logManager.log("BPEL Engine", "WARN", "JAX-WS standard client warning: JAX-WS service call bypassed/failed (Make sure osb-service-bus is running on port 8081/8085): " + ex.getMessage());
            }

            if (!payResponse.isAuthorized()) {
                logManager.log("BPEL Engine", "WARN", "BPEL Exception: Payment declined. Raising '<throw>' Activity: 'bpel:PaymentFailedFault'.");
                throw new PaymentFailedFault("Transaction failed: " + payResponse.getGatewayMessage());
            }
            logManager.log("BPEL Engine", "INFO", "Payment authorized successfully. Auth Code: " + payResponse.getAuthorizationCode());

        } catch (PaymentFailedFault fault) {
            // BPEL: <catch> PaymentFailedFault Block
            logManager.log("BPEL Engine", "ERROR", "BPEL Fault Catch: Caught 'bpel:PaymentFailedFault'. Replying with transaction failure.");
            OrderResponse failureResponse = OrderResponse.builder()
                    .orderId(processId)
                    .status("FAILED")
                    .message("PaymentFailedFault: " + fault.getMessage())
                    .totalAmount(totalAmount)
                    .bpelProcessId(processId)
                    .approvalFlowPath("CLIENT -> BPEL_RECEIVE -> OSB_INVENTORY -> OSB_PAYMENT [DECLINED] -> BPEL_FAULT_REPLY")
                    .build();
            completedInstances.put(processId, failureResponse);
            activeInstances.remove(processId);
            return ResponseEntity.ok(failureResponse);
        } catch (Exception ex) {
            logManager.log("BPEL Engine", "ERROR", "BPEL Fault Catch: Caught System Exception: " + ex.getMessage());
            OrderResponse systemError = OrderResponse.builder()
                    .orderId(processId)
                    .status("FAILED")
                    .message("System Fault: " + ex.getMessage())
                    .totalAmount(totalAmount)
                    .bpelProcessId(processId)
                    .approvalFlowPath("CLIENT -> BPEL_RECEIVE -> OSB_INVENTORY -> OSB_PAYMENT [ERROR] -> BPEL_SYSTEM_FAULT_REPLY")
                    .build();
            completedInstances.put(processId, systemError);
            activeInstances.remove(processId);
            return ResponseEntity.ok(systemError);
        }

        // 4. BPEL: <if> Activity - Check Approval Threshold (Large Orders Require Human Task)
        if (totalAmount.compareTo(BigDecimal.valueOf(10000)) > 0) {
            logManager.log("BPEL Engine", "WARN", "BPEL Activity '<if>': Total Order Amount $" + totalAmount + " exceeds approval threshold ($10,000).");
            logManager.log("BPEL Engine", "WARN", "BPEL Activity '<humanTask>': Creating User Approval Task 'ApproveLargeOrder'...");
            logManager.log("BPEL Engine", "INFO", "BPEL Process Instance hydrated and dehydrated to SOAINFRA DB. Waiting for callback...");

            OrderResponse pendingResponse = OrderResponse.builder()
                    .orderId(processId)
                    .status("PENDING_APPROVAL")
                    .message("Order amount is above $10,000. Undergoing manual review by Finance Director.")
                    .totalAmount(totalAmount)
                    .bpelProcessId(processId)
                    .approvalFlowPath("CLIENT -> BPEL_RECEIVE -> OSB_INVENTORY -> OSB_PAYMENT -> BPEL_HUMAN_TASK [BLOCKED]")
                    .build();
            
            return ResponseEntity.ok(pendingResponse);
        }

        // 5. BPEL: Asynchronous Process Continuation (Publish JMS Notification)
        completeProcessFlow(processId, request, totalAmount, "No review required (Standard Order).");

        OrderResponse finalResponse = completedInstances.get(processId);
        return ResponseEntity.ok(finalResponse);
    }

    // ─── CALLBACK ENDPOINT: Callback to Resume Dehydrated BPEL Instance ──────────
    @PostMapping("/tasks/action")
    public ResponseEntity<OrderResponse> actionTask(@RequestParam String orderId, @RequestParam String action) {
        logManager.log("BPEL Engine", "INFO", "BPEL Callback: Received Task Callback for Instance " + orderId + ". Action: " + action);

        OrderRequest request = activeInstances.get(orderId);
        if (request == null) {
            logManager.log("BPEL Engine", "ERROR", "BPEL Engine Error: Process instance " + orderId + " not found or already completed.");
            return ResponseEntity.badRequest().build();
        }

        BigDecimal totalAmount = request.getUnitPrice().multiply(BigDecimal.valueOf(request.getQuantity()));

        if ("APPROVE".equalsIgnoreCase(action)) {
            logManager.log("BPEL Engine", "INFO", "BPEL Activity '<humanTask>': Task Approved by Auditor. Resuming sequence...");
            completeProcessFlow(orderId, request, totalAmount, "Approved manually by Finance Auditor.");
        } else {
            logManager.log("BPEL Engine", "WARN", "BPEL Activity '<humanTask>': Task Rejected by Auditor. Resuming sequence...");
            logManager.log("BPEL Engine", "INFO", "BPEL Activity '<reply>': Replying with Rejection message.");

            OrderResponse rejectedResponse = OrderResponse.builder()
                    .orderId(orderId)
                    .status("REJECTED")
                    .message("Rejected during Finance Manager audit.")
                    .totalAmount(totalAmount)
                    .bpelProcessId(orderId)
                    .approvalFlowPath("CLIENT -> BPEL_RECEIVE -> OSB_INVENTORY -> OSB_PAYMENT -> BPEL_HUMAN_TASK [REJECTED] -> REPLY")
                    .build();

            completedInstances.put(orderId, rejectedResponse);
            activeInstances.remove(orderId);
        }

        return ResponseEntity.ok(completedInstances.get(orderId));
    }

    private void completeProcessFlow(String processId, OrderRequest request, BigDecimal totalAmount, String auditDetail) {
        logManager.log("BPEL Engine", "INFO", "BPEL Activity '<invoke>': Publishing asynchronous order event message to Partner Link 'JMSNotificationService'...");
        
        NotificationMessage notification = NotificationMessage.builder()
                .orderId(processId)
                .customerId(request.getCustomerId())
                .totalAmount(totalAmount)
                .status("CONFIRMED")
                .timestamp(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .build();

        try {
            jmsTemplate.convertAndSend(ActiveMQConfig.NOTIFICATION_QUEUE, notification);
            logManager.log("BPEL Engine", "INFO", "JMS Message successfully published to ActiveMQ queue: " + ActiveMQConfig.NOTIFICATION_QUEUE);
            
            String jmsPayloadXml = 
                "<jms:JMSMessage>\n" +
                "   <jms:Header>\n" +
                "      <jms:JMSDestination>" + ActiveMQConfig.NOTIFICATION_QUEUE + "</jms:JMSDestination>\n" +
                "      <jms:JMSMessageID>ID:" + UUID.randomUUID() + "</jms:JMSMessageID>\n" +
                "   </jms:Header>\n" +
                "   <jms:Body>\n" +
                "      <NotificationEvent>\n" +
                "         <OrderID>" + processId + "</OrderID>\n" +
                "         <Customer>" + request.getCustomerId() + "</Customer>\n" +
                "         <TotalPaid>" + totalAmount + "</TotalPaid>\n" +
                "         <Status>CONFIRMED</Status>\n" +
                "      </NotificationEvent>\n" +
                "   </jms:Body>\n" +
                "</jms:JMSMessage>";
            logManager.log("JMS Broker", "INFO", "ActiveMQ Broker received notification publish event.", jmsPayloadXml);

        } catch (Exception ex) {
            log.error("Failed to send JMS message: {}", ex.getMessage());
            logManager.log("BPEL Engine", "WARN", "BPEL Warning: Failed to send notification JMS to ActiveMQ broker. Routing to local fallback InMemoryJMSBroker...");
            inMemoryJmsBroker.publish(notification);
        }

        logManager.log("BPEL Engine", "INFO", "BPEL Activity '<reply>': Formatting and sending reply back to client callback endpoint.");
        
        OrderResponse successResponse = OrderResponse.builder()
                .orderId(processId)
                .status("APPROVED")
                .message("Order processed successfully. " + auditDetail)
                .totalAmount(totalAmount)
                .bpelProcessId(processId)
                .approvalFlowPath("CLIENT -> BPEL_RECEIVE -> OSB_INVENTORY -> OSB_PAYMENT -> BPEL_HUMAN_TASK [APPROVED/PASSED] -> ActiveMQ_JMS -> REPLY")
                .build();

        completedInstances.put(processId, successResponse);
        activeInstances.remove(processId);
    }

    // ─── DISTRIBUTED DIAGNOSTIC & LOG APIs ────────────────────────────────────
    @PostMapping("/logs/add")
    public ResponseEntity<Void> addLog(@RequestBody SimulationLog logEntry) {
        logManager.addLog(logEntry);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/tasks/pending")
    public ResponseEntity<List<OrderResponse>> getPendingTasks() {
        List<OrderResponse> pendingList = new ArrayList<>();
        activeInstances.forEach((pid, req) -> {
            BigDecimal totalAmount = req.getUnitPrice().multiply(BigDecimal.valueOf(req.getQuantity()));
            pendingList.add(OrderResponse.builder()
                    .orderId(pid)
                    .status("PENDING_APPROVAL")
                    .message("Order Pending Audit Verification.")
                    .totalAmount(totalAmount)
                    .bpelProcessId(pid)
                    .build());
        });
        return ResponseEntity.ok(pendingList);
    }

    @GetMapping("/logs")
    public ResponseEntity<List<SimulationLog>> getSimulationLogs() {
        return ResponseEntity.ok(logManager.getLogs());
    }

    @PostMapping("/logs/clear")
    public ResponseEntity<Void> clearLogs() {
        logManager.clear();
        return ResponseEntity.ok().build();
    }

    private static class OutOfStockFault extends RuntimeException {
        public OutOfStockFault(String msg) { super(msg); }
    }

    private static class PaymentFailedFault extends RuntimeException {
        public PaymentFailedFault(String msg) { super(msg); }
    }
}

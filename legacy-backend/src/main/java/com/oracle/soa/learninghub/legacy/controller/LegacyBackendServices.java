package com.oracle.soa.learninghub.legacy.controller;

import com.oracle.soa.learninghub.logger.DistributedLoggerClient;
import com.oracle.soa.learninghub.model.OrderModel.InventoryRequest;
import com.oracle.soa.learninghub.model.OrderModel.InventoryResponse;
import com.oracle.soa.learninghub.model.OrderModel.PaymentRequest;
import com.oracle.soa.learninghub.model.OrderModel.PaymentResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/legacy")
public class LegacyBackendServices {

    @Autowired
    private DistributedLoggerClient logManager;

    private final Map<String, Integer> inventoryDB = new HashMap<>();

    public LegacyBackendServices() {
        inventoryDB.put("ITEM001", 50); // Smartphone
        inventoryDB.put("ITEM002", 5);  // High-end Laptop
        inventoryDB.put("ITEM003", 0);  // Wireless Headphones (Out of Stock)
    }

    @PostMapping(value = "/inventory/check", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<InventoryResponse> checkInventory(@RequestBody InventoryRequest request) {
        log.info("Legacy Inventory Service called: itemId={}, quantityRequested={}", request.getItemId(), request.getQuantityRequested());
        logManager.log("Legacy Backend", "INFO", "Legacy Inventory Service invoked for Item ID: " + request.getItemId() + ", Qty: " + request.getQuantityRequested());

        int available = inventoryDB.getOrDefault(request.getItemId(), 0);
        boolean inStock = available >= request.getQuantityRequested();

        InventoryResponse response = InventoryResponse.builder()
                .itemId(request.getItemId())
                .inStock(inStock)
                .availableQuantity(available)
                .warehouseCode("CENTRAL-WH-01")
                .build();

        logManager.log("Legacy Backend", "INFO", "Inventory Result for " + request.getItemId() + ": In Stock = " + inStock + " (Available: " + available + ")");
        return ResponseEntity.ok(response);
    }

    @PostMapping(value = "/payment/process", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> processPayment(@RequestBody PaymentRequest request) {
        log.info("Legacy Payment Service called: txId={}, amount={}, cardHolder={}", 
                request.getTransactionId(), request.getAmount(), request.getCardHolder());
        logManager.log("Legacy Backend", "INFO", "Legacy Payment Service received process request for Amount: $" + request.getAmount());

        // 1. WS-Security Verification (Simulated SOAP Security check passed via OSB context)
        String wsToken = request.getWsSecurityToken();
        if (wsToken == null || !wsToken.contains("wsse:UsernameToken") || !wsToken.contains("PasswordText")) {
            log.error("Security Fault: Request is missing required WS-Security UsernameToken digest!");
            logManager.log("Legacy Backend", "ERROR", "Security Fault: Outbound request is missing required OWSM WS-Security Token!");
            
            Map<String, String> soapFault = new HashMap<>();
            soapFault.put("FaultCode", "soap:Client.NoSecurityToken");
            soapFault.put("FaultString", "WSse:Security header is invalid or missing UsernameToken credentials");
            soapFault.put("Detail", "The service requires a cryptographically hashed UsernameToken to authorize access.");
            
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(soapFault);
        }

        logManager.log("Legacy Backend", "INFO", "WS-Security verification SUCCESS. Authenticated identity SOA_System_Admin.");

        // 2. Business Logic Simulation
        String cardNumber = request.getCardNumber();
        if (cardNumber != null && cardNumber.contains("9999")) {
            log.warn("Payment Declined by gateway for cardHolder={}", request.getCardHolder());
            logManager.log("Legacy Backend", "WARN", "Legacy Gatekeeper: Transaction DECLINED for Card Holder: " + request.getCardHolder());
            return ResponseEntity.ok(PaymentResponse.builder()
                    .transactionId(request.getTransactionId())
                    .authorized(false)
                    .authorizationCode("")
                    .gatewayMessage("DECLINED: Insufficient funds or invalid card status.")
                    .riskScore("HIGH")
                    .build());
        }

        // Determine risk score based on customer segment rules
        String risk = "LOW";
        if (request.getCustomerId() != null && request.getCustomerId().toLowerCase().contains("risky")) {
            risk = "HIGH";
        } else if (request.getAmount().compareTo(BigDecimal.valueOf(5000)) > 0) {
            risk = "MEDIUM";
        }

        PaymentResponse response = PaymentResponse.builder()
                .transactionId(request.getTransactionId())
                .authorized(true)
                .authorizationCode(UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .gatewayMessage("SUCCESS: Payment processed successfully.")
                .riskScore(risk)
                .build();

        logManager.log("Legacy Backend", "INFO", "Legacy Gatekeeper: Transaction APPROVED. Auth Code: " + response.getAuthorizationCode() + " | Risk Score: " + risk);
        return ResponseEntity.ok(response);
    }
}

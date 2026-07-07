package com.oracle.soa.learninghub.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

public class OrderModel {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OrderRequest {
        private String orderId;
        private String customerId;
        private String itemId;
        private int quantity;
        private BigDecimal unitPrice;
        private String cardNumber;
        private String cardHolder;
        private String customerSegment; // VIP, REGULAR
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class OrderResponse {
        private String orderId;
        private String status;         // APPROVED, REJECTED, PENDING_APPROVAL, FAILED
        private String message;
        private BigDecimal totalAmount;
        private String bpelProcessId;
        private String approvalFlowPath; // e.g. CLIENT -> BPEL -> OSB_INV -> OSB_PMT -> HUMAN_TASK -> JMS -> REPLY
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InventoryRequest {
        private String itemId;
        private int quantityRequested;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class InventoryResponse {
        private String itemId;
        private boolean inStock;
        private int availableQuantity;
        private String warehouseCode;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentRequest {
        private String transactionId;
        private String customerId;
        private BigDecimal amount;
        private String cardNumber;
        private String cardHolder;
        private String wsSecurityToken; // Simulated UsernameToken from OSB WS-Security Policy
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentResponse {
        private String transactionId;
        private boolean authorized;
        private String authorizationCode;
        private String gatewayMessage;
        private String riskScore; // LOW, MEDIUM, HIGH
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class NotificationMessage {
        private String orderId;
        private String customerId;
        private BigDecimal totalAmount;
        private String status;
        private String timestamp;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SimulationLog {
        private String timestamp;
        private String source;      // BPEL, OSB, LEGACY, JMS
        private String severity;    // INFO, WARN, ERROR
        private String message;
        private String payload;     // XML or JSON payload string
    }
}

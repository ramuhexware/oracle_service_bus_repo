package com.oracle.soa.learninghub.osb.proxy;

import com.oracle.soa.learninghub.logger.DistributedLoggerClient;
import com.oracle.soa.learninghub.model.OrderModel.PaymentRequest;
import com.oracle.soa.learninghub.model.OrderModel.PaymentResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.UUID;

@Slf4j
@Service
public class PaymentOSBProxy {

    @Autowired
    private DistributedLoggerClient logManager;

    private final RestTemplate restTemplate;

    @Value("${legacy.backend.port:8080}")
    private String legacyPort;

    public PaymentOSBProxy(RestTemplateBuilder restTemplateBuilder) {
        this.restTemplate = restTemplateBuilder.build();
    }

    public PaymentResponse mediatePayment(String orderId, String customerId, String cardNumber, String cardHolder, BigDecimal amount) {
        logManager.log("OSB Proxy", "INFO", "OSB Proxy Service 'PaymentProxy' invoked for Order ID: " + orderId);

        // ─── 1. OSB REQUEST PIPELINE: Payload Transformation (XSLT Simulation) ───
        logManager.log("OSB Proxy", "INFO", "OSB Request Pipeline: Stage 'Transform' - Running XSLT transformation 'OrderToLegacyPaymentSOAP.xsl'...");
        
        String soapRequestXml = 
            "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:leg=\"http://xmlns.oracle.com/LegacyPayment\">\n" +
            "   <soapenv:Header/>\n" +
            "   <soapenv:Body>\n" +
            "      <leg:ProcessPaymentRequest>\n" +
            "         <leg:TransactionID>" + UUID.randomUUID().toString() + "</leg:TransactionID>\n" +
            "         <leg:CustomerID>" + customerId + "</leg:CustomerID>\n" +
            "         <leg:Amount>" + amount + "</leg:Amount>\n" +
            "         <leg:CardNumber>" + maskCard(cardNumber) + "</leg:CardNumber>\n" +
            "         <leg:CardHolder>" + cardHolder + "</leg:CardHolder>\n" +
            "      </leg:ProcessPaymentRequest>\n" +
            "   </soapenv:Body>\n" +
            "</soapenv:Envelope>";
        logManager.log("OSB Proxy", "INFO", "Payload transformed successfully to SOAP Envelope.", soapRequestXml);

        // ─── 2. OSB REQUEST PIPELINE: WS-Policy Enforcement (WS-Security UsernameToken) ───
        logManager.log("OSB Proxy", "INFO", "OSB Request Pipeline: Stage 'SecurityPolicy' - Enforcing WS-Policy: OWSM UsernameToken Client Policy...");
        
        String wsSecurityHeader = 
            "<wsse:Security xmlns:wsse=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd\">\n" +
            "   <wsse:UsernameToken>\n" +
            "      <wsse:Username>SOA_System_Admin</wsse:Username>\n" +
            "      <wsse:Password Type=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordText\">oracle12cSecured</wsse:Password>\n" +
            "   </wsse:UsernameToken>\n" +
            "</wsse:Security>";
        logManager.log("OSB Proxy", "INFO", "WS-Security Headers injected into Message Context.", wsSecurityHeader);

        // Assemble simulated headers for the SOAP service call
        String completeSoapMessage = soapRequestXml.replace("<soapenv:Header/>", "<soapenv:Header>\n" + wsSecurityHeader + "\n   </soapenv:Header>");

        // ─── 3. OSB ROUTE NODE: Dynamic Routing based on Card Type ───
        String targetRoute;
        String routeLogMessage;
        if (cardNumber.startsWith("4")) {
            targetRoute = "VisaBusinessService";
            routeLogMessage = "OSB Route Node: Dynamic Routing matched 'Visa' pattern. Routing to Business Service 'VisaBusinessService' (Endpoint: /api/legacy/payment/process).";
        } else if (cardNumber.startsWith("3")) {
            targetRoute = "AmexBusinessService";
            routeLogMessage = "OSB Route Node: Dynamic Routing matched 'Amex' pattern. Routing to Business Service 'AmexBusinessService' (Endpoint: /api/legacy/payment/process).";
        } else {
            targetRoute = "GenericPaymentBusinessService";
            routeLogMessage = "OSB Route Node: Default routing table applied. Routing to Business Service 'GenericPaymentBusinessService' (Endpoint: /api/legacy/payment/process).";
        }
        logManager.log("OSB Proxy", "INFO", routeLogMessage);

        // Make the mock outbound REST call to the legacy service, including the security token
        String url = "http://localhost:" + legacyPort + "/api/legacy/payment/process";
        PaymentRequest outboundRequest = PaymentRequest.builder()
                .transactionId(UUID.randomUUID().toString())
                .customerId(customerId)
                .amount(amount)
                .cardNumber(cardNumber)
                .cardHolder(cardHolder)
                .wsSecurityToken(wsSecurityHeader)
                .build();

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            HttpEntity<PaymentRequest> entity = new HttpEntity<>(outboundRequest, headers);
            
            logManager.log("OSB Proxy", "INFO", "OSB outbound route: invoking Business Service '" + targetRoute + "' at endpoint " + url);
            ResponseEntity<PaymentResponse> responseEntity = restTemplate.postForEntity(url, entity, PaymentResponse.class);
            PaymentResponse legacyResponse = responseEntity.getBody();

            // ─── 4. OSB RESPONSE PIPELINE: Transformation & Response mapping ───
            logManager.log("OSB Proxy", "INFO", "OSB Response Pipeline: Mediatizing SOAP payment response message...");
            String soapResponseXml = 
                "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:leg=\"http://xmlns.oracle.com/LegacyPayment\">\n" +
                "   <soapenv:Body>\n" +
                "      <leg:ProcessPaymentResponse>\n" +
                "         <leg:Authorized>" + legacyResponse.isAuthorized() + "</leg:Authorized>\n" +
                "         <leg:AuthCode>" + legacyResponse.getAuthorizationCode() + "</leg:AuthCode>\n" +
                "         <leg:Message>" + legacyResponse.getGatewayMessage() + "</leg:Message>\n" +
                "         <leg:RiskLevel>" + legacyResponse.getRiskScore() + "</leg:RiskLevel>\n" +
                "      </leg:ProcessPaymentResponse>\n" +
                "   </soapenv:Body>\n" +
                "</soapenv:Envelope>";
            logManager.log("OSB Proxy", "INFO", "Outbound SOAP response received and parsed.", soapResponseXml);

            return legacyResponse;

        } catch (HttpClientErrorException ex) {
            logManager.log("OSB Proxy", "ERROR", "OSB Outbound Invocation failed with code " + ex.getStatusCode() + ". Propagating SOAP Fault to BPEL.", ex.getResponseBodyAsString());
            throw ex;
        } catch (Exception ex) {
            logManager.log("OSB Proxy", "ERROR", "System network error invoking backend service. Raising OSB System Error: " + ex.getMessage());
            throw new RuntimeException("OSB Gateway Exception", ex);
        }
    }

    private String maskCard(String cardNumber) {
        if (cardNumber == null || cardNumber.length() < 8) return "****";
        return cardNumber.substring(0, 4) + "-XXXX-XXXX-" + cardNumber.substring(cardNumber.length() - 4);
    }
}

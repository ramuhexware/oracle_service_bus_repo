package com.oracle.soa.learninghub.connector;

import com.oracle.soa.learninghub.logger.SimulationLogManager;
import com.oracle.soa.learninghub.model.OrderModel.PaymentResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

@Slf4j
@Component
public class SoapOSBConnector {

    @Autowired
    private RestTemplate restTemplate;

    @Autowired
    private SimulationLogManager logManager;

    @Value("${osb.port:8081}")
    private String osbPort;

    public PaymentResponse callOsbPaymentService(String processId, String customerId, String cardNumber, String cardHolder, BigDecimal amount) {
        logManager.log("BPEL Engine", "INFO", "BPEL Outbound SOAP: SoapOSBConnector building outbound SOAP 1.1 Envelope request...");

        String soapEnvelope = 
            "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:pay=\"http://oracle.com/soa/payment\">\n" +
            "   <soapenv:Header>\n" +
            "      <wsse:Security xmlns:wsse=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd\">\n" +
            "         <wsse:UsernameToken>\n" +
            "            <wsse:Username>bpel-client-user</wsse:Username>\n" +
            "            <wsse:Password Type=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordText\">oracle123</wsse:Password>\n" +
            "         </wsse:UsernameToken>\n" +
            "      </wsse:Security>\n" +
            "   </soapenv:Header>\n" +
            "   <soapenv:Body>\n" +
            "      <pay:PaymentRequest>\n" +
            "         <pay:ProcessID>" + processId + "</pay:ProcessID>\n" +
            "         <pay:CustomerID>" + customerId + "</pay:CustomerID>\n" +
            "         <pay:CardNumber>" + cardNumber + "</pay:CardNumber>\n" +
            "         <pay:CardHolder>" + cardHolder + "</pay:CardHolder>\n" +
            "         <pay:Amount>" + amount + "</pay:Amount>\n" +
            "      </pay:PaymentRequest>\n" +
            "   </soapenv:Body>\n" +
            "</soapenv:Envelope>";

        logManager.log("BPEL Engine", "INFO", "Outbound SOAP Request message created.", soapEnvelope);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_XML);
        headers.add("SOAPAction", "http://oracle.com/soa/payment/processPayment");

        HttpEntity<String> entity = new HttpEntity<>(soapEnvelope, headers);
        String endpoint = "http://localhost:" + osbPort + "/api/osb/payment/soap";

        try {
            logManager.log("BPEL Engine", "INFO", "BPEL Invoker: Dispatching HTTP POST to OSB SOAP Proxy: " + endpoint);
            String soapResponseXml = restTemplate.postForObject(endpoint, entity, String.class);
            logManager.log("BPEL Engine", "INFO", "BPEL Invoker: Inbound SOAP response received from OSB.");

            return parseSoapResponse(soapResponseXml);
        } catch (Exception ex) {
            log.error("SOAP Connection failed: {}", ex.getMessage());
            logManager.log("BPEL Engine", "ERROR", "BPEL Invoker: SOAP communication failure with OSB: " + ex.getMessage());
            return PaymentResponse.builder()
                    .authorized(false)
                    .gatewayMessage("SOAP Connection Error: " + ex.getMessage())
                    .build();
        }
    }

    private PaymentResponse parseSoapResponse(String soapXml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc = builder.parse(new ByteArrayInputStream(soapXml.getBytes(StandardCharsets.UTF_8)));

        String status = getElementValue(doc, "Status");
        String authCode = getElementValue(doc, "AuthorizationCode");
        String msg = getElementValue(doc, "GatewayMessage");

        return PaymentResponse.builder()
                .authorized("APPROVED".equalsIgnoreCase(status))
                .authorizationCode(authCode)
                .gatewayMessage(msg)
                .build();
    }

    private String getElementValue(Document doc, String localName) {
        NodeList list = doc.getElementsByTagNameNS("*", localName);
        if (list.getLength() > 0) {
            return list.item(0).getTextContent();
        }
        return "";
    }
}

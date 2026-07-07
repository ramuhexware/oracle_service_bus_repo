package com.oracle.soa.learninghub.osb.controller;

import com.oracle.soa.learninghub.logger.DistributedLoggerClient;
import com.oracle.soa.learninghub.model.OrderModel.PaymentResponse;
import com.oracle.soa.learninghub.osb.proxy.PaymentOSBProxy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/osb/payment")
@CrossOrigin(origins = "*")
public class PaymentOSBController {

    @Autowired
    private PaymentOSBProxy paymentProxy;

    @Autowired
    private DistributedLoggerClient logManager;

    @PostMapping(value = "/soap", consumes = MediaType.TEXT_XML_VALUE, produces = MediaType.TEXT_XML_VALUE)
    public ResponseEntity<String> processSoapPayment(@RequestBody String soapEnvelope) {
        logManager.log("OSB Proxy", "INFO", "OSB Entry Point: Received inbound SOAP request at /api/osb/payment/soap");
        logManager.log("OSB Proxy", "INFO", "Inbound SOAP Request Envelope received.", soapEnvelope);

        try {
            // Parse XML payload
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            Document doc = builder.parse(new ByteArrayInputStream(soapEnvelope.getBytes(StandardCharsets.UTF_8)));

            // Extract values using TagNameNS
            String processId = getElementValue(doc, "ProcessID");
            String customerId = getElementValue(doc, "CustomerID");
            String cardNumber = getElementValue(doc, "CardNumber");
            String cardHolder = getElementValue(doc, "CardHolder");
            String amountStr = getElementValue(doc, "Amount");
            BigDecimal amount = new BigDecimal(amountStr != null && !amountStr.isEmpty() ? amountStr : "0.0");

            // Delegate to the business routing logic in PaymentOSBProxy
            PaymentResponse response = paymentProxy.mediatePayment(processId, customerId, cardNumber, cardHolder, amount);

            // Construct SOAP Response Envelope
            String soapResponseXml = 
                "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:pay=\"http://oracle.com/soa/payment\">\n" +
                "   <soapenv:Body>\n" +
                "      <pay:PaymentResponse>\n" +
                "         <pay:Status>" + (response.isAuthorized() ? "APPROVED" : "DECLINED") + "</pay:Status>\n" +
                "         <pay:AuthorizationCode>" + response.getAuthorizationCode() + "</pay:AuthorizationCode>\n" +
                "         <pay:GatewayMessage>" + response.getGatewayMessage() + "</pay:GatewayMessage>\n" +
                "      </pay:PaymentResponse>\n" +
                "   </soapenv:Body>\n" +
                "</soapenv:Envelope>";

            logManager.log("OSB Proxy", "INFO", "OSB Response Pipeline: Outbound SOAP Response Envelope created.", soapResponseXml);
            return ResponseEntity.ok()
                    .contentType(MediaType.TEXT_XML)
                    .body(soapResponseXml);

        } catch (Exception ex) {
            logManager.log("OSB Proxy", "ERROR", "OSB SOAP processing failed: " + ex.getMessage());
            String soapFault = 
                "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\">\n" +
                "   <soapenv:Body>\n" +
                "      <soapenv:Fault>\n" +
                "         <faultcode>soapenv:Server</faultcode>\n" +
                "         <faultstring>" + ex.getMessage() + "</faultstring>\n" +
                "      </soapenv:Fault>\n" +
                "   </soapenv:Body>\n" +
                "</soapenv:Envelope>";
            return ResponseEntity.status(500)
                    .contentType(MediaType.TEXT_XML)
                    .body(soapFault);
        }
    }

    private String getElementValue(Document doc, String localName) {
        NodeList list = doc.getElementsByTagNameNS("*", localName);
        if (list.getLength() > 0) {
            return list.item(0).getTextContent();
        }
        return "";
    }
}

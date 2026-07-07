package com.oracle.soa.learninghub.connector;

import javax.jws.WebMethod;
import javax.jws.WebParam;
import javax.jws.WebResult;
import javax.jws.WebService;
import javax.jws.soap.SOAPBinding;
import javax.xml.namespace.QName;
import javax.xml.ws.Service;
import java.net.URL;
import java.math.BigDecimal;

public class SoapConsumer {

    @WebService(targetNamespace = "http://oracle.com/soa/payment", name = "PaymentSoapService")
    @SOAPBinding(style = SOAPBinding.Style.RPC)
    public interface PaymentSoapService {
        @WebMethod
        @WebResult(name = "status")
        String processPayment(
            @WebParam(name = "processId") String processId,
            @WebParam(name = "customerId") String customerId,
            @WebParam(name = "cardNumber") String cardNumber,
            @WebParam(name = "cardHolder") String cardHolder,
            @WebParam(name = "amount") double amount
        );
    }

    public static String invokeSoapService(String wsdlUrl, String processId, String customerId, String cardNumber, String cardHolder, BigDecimal amount) throws Exception {
        URL url = new URL(wsdlUrl);
        QName qname = new QName("http://oracle.com/soa/payment", "PaymentSoapServiceService");
        Service service = Service.create(url, qname);
        PaymentSoapService port = service.getPort(PaymentSoapService.class);
        return port.processPayment(processId, customerId, cardNumber, cardHolder, amount.doubleValue());
    }
}

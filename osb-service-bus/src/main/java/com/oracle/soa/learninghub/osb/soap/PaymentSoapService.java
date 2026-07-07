package com.oracle.soa.learninghub.osb.soap;

import com.oracle.soa.learninghub.logger.DistributedLoggerClient;
import com.oracle.soa.learninghub.model.OrderModel.PaymentResponse;
import com.oracle.soa.learninghub.osb.proxy.PaymentOSBProxy;

import javax.jws.WebMethod;
import javax.jws.WebParam;
import javax.jws.WebResult;
import javax.jws.WebService;
import javax.jws.soap.SOAPBinding;
import java.math.BigDecimal;

@WebService(targetNamespace = "http://oracle.com/soa/payment", name = "PaymentSoapService")
@SOAPBinding(style = SOAPBinding.Style.RPC)
public class PaymentSoapService {

    private final PaymentOSBProxy paymentProxy;
    private final DistributedLoggerClient logManager;

    public PaymentSoapService(PaymentOSBProxy paymentProxy, DistributedLoggerClient logManager) {
        this.paymentProxy = paymentProxy;
        this.logManager = logManager;
    }

    // Default constructor required by JAX-WS
    public PaymentSoapService() {
        this.paymentProxy = null;
        this.logManager = null;
    }

    @WebMethod
    @WebResult(name = "status")
    public String processPayment(
            @WebParam(name = "processId") String processId,
            @WebParam(name = "customerId") String customerId,
            @WebParam(name = "cardNumber") String cardNumber,
            @WebParam(name = "cardHolder") String cardHolder,
            @WebParam(name = "amount") double amount
    ) {
        if (logManager != null) {
            logManager.log("OSB SOAP Port", "INFO", "JAX-WS SOAP Endpoint: Received processPayment call for customer: " + customerId + " via WSDL binding.");
        }
        
        if (paymentProxy == null) {
            return "ERROR: Service not initialized";
        }

        try {
            PaymentResponse response = paymentProxy.mediatePayment(
                    processId, 
                    customerId, 
                    cardNumber, 
                    cardHolder, 
                    BigDecimal.valueOf(amount)
            );
            return response.isAuthorized() ? "APPROVED" : "DECLINED";
        } catch (Exception ex) {
            if (logManager != null) {
                logManager.log("OSB SOAP Port", "ERROR", "JAX-WS SOAP Endpoint Error: " + ex.getMessage());
            }
            return "ERROR: " + ex.getMessage();
        }
    }
}

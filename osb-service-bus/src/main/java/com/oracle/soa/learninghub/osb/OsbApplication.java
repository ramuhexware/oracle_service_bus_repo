package com.oracle.soa.learninghub.osb;

import com.oracle.soa.learninghub.logger.DistributedLoggerClient;
import com.oracle.soa.learninghub.osb.proxy.PaymentOSBProxy;
import com.oracle.soa.learninghub.osb.soap.PaymentSoapService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import javax.annotation.PostConstruct;
import javax.xml.ws.Endpoint;

@SpringBootApplication
public class OsbApplication {

    @Autowired
    private PaymentOSBProxy paymentProxy;

    @Autowired
    private DistributedLoggerClient logManager;

    public static void main(String[] args) {
        SpringApplication.run(OsbApplication.class, args);
    }

    @PostConstruct
    public void publishSoapWebService() {
        try {
            String address = "http://0.0.0.0:8085/api/osb/payment";
            Endpoint.publish(address, new PaymentSoapService(paymentProxy, logManager));
            System.out.println(">>> OSB JAX-WS Web Service WSDL published at: " + address + "?wsdl");
        } catch (Exception ex) {
            System.err.println(">>> Failed to publish OSB JAX-WS Web Service: " + ex.getMessage());
        }
    }
}

const xmlDefinitions = {
    'composite.xml': `<?xml version="1.0" encoding="UTF-8" ?>
<!-- Oracle SOA Composite Definition -->
<composite name="OrderProcessingComposite"
           revision="1.0"
           label="OrderProcessing"
           mode="active"
           state="on"
           xmlns="http://xmlns.oracle.com/sca/1.0"
           xmlns:ui="http://xmlns.oracle.com/soa/designer/">

    <!-- Service exposed to clients (Entry point) -->
    <service name="OrderService_EP" ui:wsdlLocation="WSDLs/OrderService.wsdl">
        <interface.wsdl interface="http://xmlns.oracle.com/OrderService#wsdl.interface(OrderPort)"/>
        <binding.ws port="http://xmlns.oracle.com/OrderService#wsdl.endpoint(OrderService_EP/OrderPort_pt)"/>
    </service>

    <property name="productVersion" type="xs:string" many="false">12.2.1.4.0</property>

    <!-- BPEL Process Component (Orchestration Engine) -->
    <component name="OrderBPELProcess">
        <implementation.bpel src="BPEL/OrderOrchestration.bpel"/>
        <componentType>
            <service name="client" ui:wsdlLocation="WSDLs/OrderService.wsdl">
                <interface.wsdl interface="http://xmlns.oracle.com/OrderService#wsdl.interface(OrderPort)"/>
            </service>
            <reference name="InventoryServiceRef" ui:wsdlLocation="WSDLs/InventoryService.wsdl"/>
            <reference name="PaymentOSBProxyRef" ui:wsdlLocation="WSDLs/PaymentOSBProxy.wsdl"/>
            <reference name="JMSNotificationRef" ui:wsdlLocation="WSDLs/JMSNotificationService.wsdl"/>
        </componentType>
    </component>

    <!-- OSB Reference Component (Service Virtualization Gateway) -->
    <reference name="PaymentOSBProxyRef" ui:wsdlLocation="WSDLs/PaymentOSBProxy.wsdl">
        <interface.wsdl interface="http://xmlns.oracle.com/PaymentOSBProxy#wsdl.interface(PaymentPort)"/>
        <binding.ws port="http://xmlns.oracle.com/PaymentOSBProxy#wsdl.endpoint(PaymentOSBProxy/PaymentPort_pt)"
                    location="http://localhost:8082/api/osb/payment/process"/>
    </reference>

    <!-- External Legacy Inventory SOAP Reference -->
    <reference name="InventoryServiceRef" ui:wsdlLocation="WSDLs/InventoryService.wsdl">
        <interface.wsdl interface="http://xmlns.oracle.com/InventoryService#wsdl.interface(InventoryPort)"/>
        <binding.ws port="http://xmlns.oracle.com/InventoryService#wsdl.endpoint(InventoryService/InventoryPort_pt)"
                    location="http://localhost:8082/api/legacy/inventory/check"/>
    </reference>

    <!-- Wire Services to Components -->
    <wire>
        <source.uri>OrderService_EP</source.uri>
        <target.uri>OrderBPELProcess/client</target.uri>
    </wire>
    <wire>
        <source.uri>OrderBPELProcess/InventoryServiceRef</source.uri>
        <target.uri>InventoryServiceRef</target.uri>
    </wire>
    <wire>
        <source.uri>OrderBPELProcess/PaymentOSBProxyRef</source.uri>
        <target.uri>PaymentOSBProxyRef</target.uri>
    </wire>
</composite>`,

    'OrderOrchestration.bpel': `<?xml version="1.0" encoding="UTF-8" ?>
<!-- BPEL Process Definition (Orchestrator) -->
<process name="OrderOrchestration"
         targetNamespace="http://xmlns.oracle.com/OrderOrchestration"
         xmlns="http://docs.oasis-open.org/wsbpel/2.0/process/executable"
         xmlns:client="http://xmlns.oracle.com/OrderOrchestration"
         xmlns:inv="http://xmlns.oracle.com/InventoryService"
         xmlns:osb="http://xmlns.oracle.com/PaymentOSBProxy"
         xmlns:jms="http://xmlns.oracle.com/JMSNotification"
         xmlns:xsd="http://www.w3.org/2001/XMLSchema">

    <!-- Partner Links section: Connections to client and backend systems -->
    <partnerLinks>
        <partnerLink name="client" partnerLinkType="client:OrderOrchestration" myRole="Provider"/>
        <partnerLink name="InventoryService" partnerLinkType="inv:InventoryServiceLT" partnerRole="Provider"/>
        <partnerLink name="PaymentOSBProxy" partnerLinkType="osb:PaymentOSBProxyLT" partnerRole="Provider"/>
        <partnerLink name="JMSNotification" partnerLinkType="jms:JMSNotificationLT" partnerRole="Provider"/>
    </partnerLinks>

    <!-- Process Variables for holding message contents -->
    <variables>
        <variable name="inputVar" messageType="client:OrderRequestMessage"/>
        <variable name="outputVar" messageType="client:OrderResponseMessage"/>
        <variable name="invInput" messageType="inv:InventoryCheckRequest"/>
        <variable name="invOutput" messageType="inv:InventoryCheckResponse"/>
        <variable name="payInput" messageType="osb:PaymentProcessRequest"/>
        <variable name="payOutput" messageType="osb:PaymentProcessResponse"/>
        <variable name="jmsInput" messageType="jms:NotificationRequest"/>
        <variable name="orderTotal" type="xsd:decimal"/>
    </variables>

    <!-- BPEL Fault Handlers: Catch exceptions and perform rollbacks -->
    <faultHandlers>
        <catch faultName="client:OutOfStockFault">
            <sequence>
                <assign name="AssignOutOfStockReply">
                    <copy>
                        <from>"REJECTED"</from>
                        <to>$outputVar.payload/status</to>
                    </copy>
                    <copy>
                        <from>"OutOfStockFault: Item requested is unavailable."</from>
                        <to>$outputVar.payload/message</to>
                    </copy>
                </assign>
                <reply name="ReplyOutOfStock" partnerLink="client" 
                       portType="client:OrderPort" operation="process" variable="outputVar"/>
            </sequence>
        </catch>
        <catch faultName="client:PaymentFailedFault">
            <sequence>
                <assign name="AssignPaymentFailedReply">
                    <copy>
                        <from>"FAILED"</from>
                        <to>$outputVar.payload/status</to>
                    </copy>
                    <copy>
                        <from>"PaymentFailedFault: Authorisation denied."</from>
                        <to>$outputVar.payload/message</to>
                    </copy>
                </assign>
                <reply name="ReplyPaymentFailed" partnerLink="client" 
                       portType="client:OrderPort" operation="process" variable="outputVar"/>
            </sequence>
        </catch>
    </faultHandlers>

    <!-- Main Process Execution Sequence -->
    <sequence name="main">
        <!-- 1. Receive client request -->
        <receive name="ReceiveOrder" partnerLink="client" 
                 portType="client:OrderPort" operation="process" 
                 variable="inputVar" createInstance="yes"/>

        <!-- 2. Assign and calculate values -->
        <assign name="AssignInventoryInput">
            <copy>
                <from>$inputVar.payload/itemId</from>
                <to>$invInput.payload/itemId</to>
            </copy>
            <copy>
                <from>$inputVar.payload/quantity</from>
                <to>$invInput.payload/quantityRequested</to>
            </copy>
            <copy>
                <from>$inputVar.payload/unitPrice * $inputVar.payload/quantity</from>
                <to>$orderTotal</to>
            </copy>
        </assign>

        <!-- 3. Invoke Inventory Service -->
        <invoke name="InvokeInventoryCheck" partnerLink="InventoryService" 
                portType="inv:InventoryPort" operation="check" 
                inputVariable="invInput" outputVariable="invOutput"/>

        <!-- Validate inventory results -->
        <if name="CheckInventoryResponse">
            <condition>$invOutput.payload/inStock = false()</condition>
            <throw name="ThrowOutOfStock" faultName="client:OutOfStockFault"/>
        </if>

        <!-- 4. Invoke Payment Gateway via OSB -->
        <assign name="AssignPaymentInput">
            <copy>
                <from>$inputVar.payload/customerId</from>
                <to>$payInput.payload/customerId</to>
            </copy>
            <copy>
                <from>$orderTotal</from>
                <to>$payInput.payload/amount</to>
            </copy>
            <copy>
                <from>$inputVar.payload/cardNumber</from>
                <to>$payInput.payload/cardNumber</to>
            </copy>
        </assign>

        <invoke name="InvokePaymentOSB" partnerLink="PaymentOSBProxy" 
                portType="osb:PaymentPort" operation="processPayment" 
                inputVariable="payInput" outputVariable="payOutput"/>

        <if name="CheckPaymentResponse">
            <condition>$payOutput.payload/authorized = false()</condition>
            <throw name="ThrowPaymentDeclined" faultName="client:PaymentFailedFault"/>
        </if>

        <!-- 5. Conditional Audit Task: Manual HumanTask if Total > $10,000 -->
        <if name="CheckAuditLimit">
            <condition>$orderTotal > 10000</condition>
            <sequence name="HumanTaskSequence">
                <!-- Human Task orchestration suspends process state to hydration store -->
                <extensionActivity>
                    <humanTask name="FinanceApprovalTask" 
                               taskDefinition="FinanceApproval.task" 
                               outcomeVariable="approvalOutcome"/>
                </extensionActivity>
                <if name="CheckApprovalOutcome">
                    <condition>$approvalOutcome != 'APPROVE'</condition>
                    <sequence>
                        <assign name="AssignAuditRejected">
                            <copy>
                                <from>"REJECTED"</from>
                                <to>$outputVar.payload/status</to>
                            </copy>
                            <copy>
                                <from>"Auditor rejected the purchase request."</from>
                                <to>$outputVar.payload/message</to>
                            </copy>
                        </assign>
                        <reply name="ReplyAuditRejection" partnerLink="client" 
                               portType="client:OrderPort" operation="process" variable="outputVar"/>
                        <exit/>
                    </sequence>
                </if>
            </sequence>
        </if>

        <!-- 6. Publish asynchronous notification event via JMS -->
        <assign name="AssignJmsNotification">
            <copy>
                <from>$inputVar.payload/orderId</from>
                <to>$jmsInput.payload/orderId</to>
            </copy>
            <copy>
                <from>$orderTotal</from>
                <to>$jmsInput.payload/totalAmount</to>
            </copy>
            <copy>
                <from>"APPROVED"</from>
                <to>$jmsInput.payload/status</to>
            </copy>
        </assign>
        <invoke name="PublishJMSNotification" partnerLink="JMSNotification" 
                portType="jms:JMSPort" operation="publish" inputVariable="jmsInput"/>

        <!-- 7. Reply success response back to Client -->
        <assign name="AssignSuccessResponse">
            <copy>
                <from>"APPROVED"</from>
                <to>$outputVar.payload/status</to>
            </copy>
            <copy>
                <from>"Order processed and confirmed successfully."</from>
                <to>$outputVar.payload/message</to>
            </copy>
            <copy>
                <from>$orderTotal</from>
                <to>$outputVar.payload/totalAmount</to>
            </copy>
        </assign>
        <reply name="ReplySuccess" partnerLink="client" 
               portType="client:OrderPort" operation="process" variable="outputVar"/>
    </sequence>
</process>`,

    'PaymentPipeline.pipeline': `<?xml version="1.0" encoding="UTF-8"?>
<!-- OSB Pipeline Definition: Processing, Transformation, Dynamic Routing -->
<con:pipelineEntry xmlns:con="http://www.bea.com/wli/sb/pipeline/config"
                   xmlns:con1="http://www.bea.com/wli/sb/stages/transform/config"
                   xmlns:con2="http://www.bea.com/wli/sb/stages/routing/config">
    <con:coreEntry>
        <con:binding type="SOAP" isSoap12="false" xsi:type="con:SoapBindingType"
                     xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
            <con:wsdl ref="PaymentSystem/WSDLs/PaymentOSBProxy"/>
            <con:binding name="PaymentPortSOAPBinding" namespace="http://xmlns.oracle.com/PaymentOSBProxy"/>
        </con:binding>
    </con:coreEntry>
    
    <con:router>
        <!-- Pipeline Pairs handle request and response flows -->
        <con:pipeline type="request" name="request-pipeline">
            <con:stage name="ValidateAndTransform">
                <con:context/>
                <con:actions>
                    <!-- Apply XSLT transformation to map variables to legacy format -->
                    <con1:assign varName="body">
                        <con1:xsltTransform>
                            <con1:resource ref="PaymentSystem/Transformations/OrderToLegacyPaymentSOAP"/>
                            <con1:input>$body/paymentRequest</con1:input>
                        </con1:xsltTransform>
                    </con1:assign>
                    
                    <!-- Inject WS-Security UsernameToken credentials (WS-Policy enforcement) -->
                    <con1:insert varName="header">
                        <con1:location xpath=".">$header</con1:location>
                        <con1:where>first-child</con1:where>
                        <con1:content>
                            <wsse:Security xmlns:wsse="http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd">
                                <wsse:UsernameToken>
                                    <wsse:Username>SOA_System_Admin</wsse:Username>
                                    <wsse:Password Type="PasswordText">oracle12cSecured</wsse:Password>
                                </wsse:UsernameToken>
                            </wsse:Security>
                        </con1:content>
                    </con1:insert>
                </con:actions>
            </con:stage>
        </con:pipeline>
        
        <con:pipeline type="response" name="response-pipeline">
            <con:stage name="ResponseTransform">
                <con:actions>
                    <!-- Map legacy response properties back to canonical XML format -->
                    <con1:replace varName="body" contents-only="true">
                        <con1:xsltTransform>
                            <con1:resource ref="PaymentSystem/Transformations/LegacyResponseToOrderResponse"/>
                            <con1:input>$body/legacyPaymentResponse</con1:input>
                        </con1:xsltTransform>
                    </con1:replace>
                </con:actions>
            </con:stage>
        </con:pipeline>
        
        <!-- OSB Route Node: Handles communication and Dynamic Routing -->
        <con:route-node name="RouteNode">
            <con:actions>
                <con2:route>
                    <con2:service ref="PaymentSystem/BusinessServices/GenericPaymentBS" xsi:type="con:RefType"
                                 xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"/>
                    <con2:operation>processPayment</con2:operation>
                    <con2:outboundTransform>
                        <!-- Dynamic routing based on payload properties -->
                        <con1:ifThenElse>
                            <con1:case>
                                <con1:condition>fn:starts-with($body//cardNumber, '4')</con1:condition>
                                <con1:actions>
                                    <con2:route-to service="PaymentSystem/BusinessServices/VisaMerchantBS"/>
                                </con1:actions>
                            </con1:case>
                            <con1:case>
                                <con1:condition>fn:starts-with($body//cardNumber, '3')</con1:condition>
                                <con1:actions>
                                    <con2:route-to service="PaymentSystem/BusinessServices/AmexMerchantBS"/>
                                </con1:actions>
                            </con1:case>
                        </con1:ifThenElse>
                    </con2:outboundTransform>
                </con2:route>
            </con:actions>
        </con:route-node>
    </con:router>
</con:pipelineEntry>`,

    'PaymentProxy.proxy': `<?xml version="1.0" encoding="UTF-8"?>
<!-- OSB Proxy Service Definition (Interface Specification) -->
<ser:proxyServiceEntry xmlns:ser="http://www.bea.com/wli/sb/services"
                       xmlns:tran="http://www.bea.com/wli/sb/transports"
                       xmlns:http="http://www.bea.com/wli/sb/transports/http"
                       xmlns:env="http://www.bea.com/wli/config/env">
    <ser:coreEntry>
        <ser:binding type="SOAP" isSoap12="false" xsi:type="con:SoapBindingType"
                     xmlns:con="http://www.bea.com/wli/sb/services/bindings/config"
                     xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
            <con:wsdl ref="PaymentSystem/WSDLs/PaymentOSBProxy"/>
            <con:binding name="PaymentPortSOAPBinding" namespace="http://xmlns.oracle.com/PaymentOSBProxy"/>
        </ser:binding>
        <ser:security>
            <!-- Bind an OWSM policy for username/password authentication -->
            <con:owsmPolicy ref="oracle/wss_username_token_service_policy"
                            xmlns:con="http://www.bea.com/wli/sb/services/security/config"/>
        </ser:security>
    </ser:coreEntry>
    
    <ser:endpointConfig>
        <tran:provider-id>http</tran:provider-id>
        <tran:inbound>true</tran:inbound>
        <tran:URI>
            <env:value>/PaymentSystem/Proxy/PaymentProxy</env:value>
        </tran:URI>
        <tran:inbound-properties/>
        <tran:provider-specific>
            <http:inbound-properties/>
        </tran:provider-specific>
    </ser:endpointConfig>
</ser:proxyServiceEntry>`,

    'PaymentService.wsdl': `<?xml version="1.0" encoding="UTF-8"?>
<!-- Legacy Payment SOAP WSDL (Web Service Description Language) -->
<wsdl:definitions name="PaymentService"
                  targetNamespace="http://xmlns.oracle.com/LegacyPayment"
                  xmlns:wsdl="http://schemas.xmlsoap.org/wsdl/"
                  xmlns:tns="http://xmlns.oracle.com/LegacyPayment"
                  xmlns:soap="http://schemas.xmlsoap.org/wsdl/soap/"
                  xmlns:xsd="http://www.w3.org/2001/XMLSchema">

    <wsdl:types>
        <xsd:schema targetNamespace="http://xmlns.oracle.com/LegacyPayment">
            <xsd:element name="ProcessPaymentRequest">
                <xsd:complexType>
                    <xsd:sequence>
                        <xsd:element name="TransactionID" type="xsd:string"/>
                        <xsd:element name="CustomerID" type="xsd:string"/>
                        <xsd:element name="Amount" type="xsd:decimal"/>
                        <xsd:element name="CardNumber" type="xsd:string"/>
                        <xsd:element name="CardHolder" type="xsd:string"/>
                    </xsd:sequence>
                </xsd:complexType>
            </xsd:element>
            
            <xsd:element name="ProcessPaymentResponse">
                <xsd:complexType>
                    <xsd:sequence>
                        <xsd:element name="Authorized" type="xsd:boolean"/>
                        <xsd:element name="AuthCode" type="xsd:string"/>
                        <xsd:element name="Message" type="xsd:string"/>
                        <xsd:element name="RiskLevel" type="xsd:string"/>
                    </xsd:sequence>
                </xsd:complexType>
            </xsd:element>
        </xsd:schema>
    </wsdl:types>

    <wsdl:message name="PaymentRequestMsg">
        <wsdl:part name="parameters" element="tns:ProcessPaymentRequest"/>
    </wsdl:message>
    
    <wsdl:message name="PaymentResponseMsg">
        <wsdl:part name="parameters" element="tns:ProcessPaymentResponse"/>
    </wsdl:message>

    <wsdl:portType name="PaymentPort">
        <wsdl:operation name="processPayment">
            <wsdl:input message="tns:PaymentRequestMsg"/>
            <wsdl:output message="tns:PaymentResponseMsg"/>
        </wsdl:operation>
    </wsdl:portType>

    <wsdl:binding name="PaymentPortSOAPBinding" type="tns:PaymentPort">
        <soap:binding style="document" transport="http://schemas.xmlsoap.org/soap/http"/>
        <wsdl:operation name="processPayment">
            <soap:operation soapAction="http://xmlns.oracle.com/LegacyPayment/processPayment"/>
            <wsdl:input>
                <soap:body use="literal"/>
            </wsdl:input>
            <wsdl:output>
                <soap:body use="literal"/>
            </wsdl:output>
        </wsdl:operation>
    </wsdl:binding>

    <wsdl:service name="PaymentService">
        <wsdl:port name="PaymentPortSOAP" binding="tns:PaymentPortSOAPBinding">
            <soap:address location="http://localhost:8082/api/legacy/payment/process"/>
        </wsdl:port>
    </wsdl:service>
</wsdl:definitions>`,

    'InventoryService.wsdl': `<?xml version="1.0" encoding="UTF-8"?>
<!-- Legacy Inventory SOAP WSDL -->
<wsdl:definitions name="InventoryService"
                  targetNamespace="http://xmlns.oracle.com/InventoryService"
                  xmlns:wsdl="http://schemas.xmlsoap.org/wsdl/"
                  xmlns:tns="http://xmlns.oracle.com/InventoryService"
                  xmlns:soap="http://schemas.xmlsoap.org/wsdl/soap/"
                  xmlns:xsd="http://www.w3.org/2001/XMLSchema">

    <wsdl:types>
        <xsd:schema targetNamespace="http://xmlns.oracle.com/InventoryService">
            <xsd:element name="InventoryCheckRequest">
                <xsd:complexType>
                    <xsd:sequence>
                        <xsd:element name="itemId" type="xsd:string"/>
                        <xsd:element name="quantityRequested" type="xsd:int"/>
                    </xsd:sequence>
                </xsd:complexType>
            </xsd:element>
            
            <xsd:element name="InventoryCheckResponse">
                <xsd:complexType>
                    <xsd:sequence>
                        <xsd:element name="itemId" type="xsd:string"/>
                        <xsd:element name="inStock" type="xsd:boolean"/>
                        <xsd:element name="availableQuantity" type="xsd:int"/>
                        <xsd:element name="warehouseCode" type="xsd:string"/>
                    </xsd:sequence>
                </xsd:complexType>
            </xsd:element>
        </xsd:schema>
    </wsdl:types>

    <wsdl:message name="InventoryRequestMsg">
        <wsdl:part name="parameters" element="tns:InventoryCheckRequest"/>
    </wsdl:message>
    
    <wsdl:message name="InventoryResponseMsg">
        <wsdl:part name="parameters" element="tns:InventoryCheckResponse"/>
    </wsdl:message>

    <wsdl:portType name="InventoryPort">
        <wsdl:operation name="check">
            <wsdl:input message="tns:InventoryRequestMsg"/>
            <wsdl:output message="tns:InventoryResponseMsg"/>
        </wsdl:operation>
    </wsdl:portType>

    <wsdl:binding name="InventoryPortSOAPBinding" type="tns:InventoryPort">
        <soap:binding style="document" transport="http://schemas.xmlsoap.org/soap/http"/>
        <wsdl:operation name="check">
            <soap:operation soapAction="http://xmlns.oracle.com/InventoryService/check"/>
            <wsdl:input>
                <soap:body use="literal"/>
            </wsdl:input>
            <wsdl:output>
                <soap:body use="literal"/>
            </wsdl:output>
        </wsdl:operation>
    </wsdl:binding>
</wsdl:definitions>`
};

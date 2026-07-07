# Oracle Service Bus & BPEL Learning Hub (Java 8 Simulator)

This repository contains a high-fidelity educational simulation application designed to teach the fundamentals of **Oracle Service Bus (OSB)** and **BPEL Process Manager** using Oracle SOA Suite design patterns. 

Built strictly on **Java 8** and **Spring Boot 2.7.18**, it provides a stunning, interactive glassmorphism dashboard that visualizes runtime message transformations, dynamic routing, policy enforcement (WS-Security), and stateful human workflows.

---

## 🛠️ Technology Stack

- **Backend**: Spring Boot 2.7.18 (Java 8 compatible), Spring JMS, Jackson XML
- **Message Broker**: Apache ActiveMQ (via Docker Compose)
- **Frontend**: Single Page Application (HTML5, Vanilla CSS, JS, SVG flow visualizers)

---

## 🏗️ Simulation Scenario: Order Processing System

The simulation executes a classic enterprise service orchestration flow:
1. **Client** submits an Order (Item, Price, Card, Customer Profile).
2. **BPEL Process (`OrderBPELProcess`)** acts as the orchestrator:
   - Receives the request (`<receive>` activity).
   - Calls the **Inventory SOAP Service** (via OSB Virtual Proxy). If out of stock, it catches an `OutOfStockFault`.
   - Calls the **Payment SOAP Service** (via OSB Proxy).
     - **OSB Proxy** intercepts, transforms the JSON payload to SOAP XML, injects a cryptographically simulated **WS-Security UsernameToken** header, and performs dynamic routing based on card number (Visa vs. Amex).
   - Checks if the total value exceeds **$10,000**. If true, it dehydrates the process state and blocks on a **Human Task** (Finance Auditor approval).
   - Publishes an asynchronous notification message to the queue (JMS Producer pattern).
   - Replies (`<reply>` activity) to the Client.
3. **JMS Consumer** asynchronously reads the queue, processes the event, and updates the simulator logs with the delivery trace.

---

## 🧩 BPEL Simulation Architecture

In a production Oracle SOA Suite setup, processes are defined in XML files with a `.bpel` extension (e.g., `OrderOrchestration.bpel`) and compiled to run on WebLogic. 

To keep this application lightweight and zero-install, **we simulate the BPEL engine in Java** while exposing the **actual production XML files in the UI**:
*   **Actual `.bpel` File Location**: Housed inside [xml-definitions.js](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/src/main/resources/static/js/xml-definitions.js) (key: `OrderOrchestration.bpel`). You can inspect it directly under the **SOA XML Explorer** tab on the dashboard.
*   **Java Simulator Mapping**: The [OrderBPELProcess.java](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/src/main/java/com/oracle/soa/learninghub/bpel/OrderBPELProcess.java) class executes Java logic that mimics the exact behavior of BPEL XML activities:

| Java Code in `OrderBPELProcess.java` | Corresponding BPEL XML Tag | Role in Process |
| :--- | :--- | :--- |
| `@PostMapping("/submit")` | `<receive>` | Listens for incoming client payloads to trigger a new process instance. |
| `BigDecimal totalAmount = qty * price` | `<assign>` + `<copy>` | Performs data manipulation and variable mapping. |
| `restTemplate.postForObject(...)` | `<invoke>` (Inventory WS) | Synchronously calls the Inventory partner link. |
| `soapOSBConnector.callOsb(...)` | `<invoke>` (OSB SOAP Proxy) | Synchronously calls the Payment service over SOAP. |
| `activeInstances.put(processId, request)` | **Dehydration** | Simulates state serialization to database during human wait phases. |
| `/tasks/action` callback method | **Rehydration** / Callback | Restores process variables from the store and resumes execution. |
| `try-catch (OutOfStockFault)` | `<faultHandlers>` + `<catch>` | Exception capture and routing to error response sequences. |
| `jmsTemplate.convertAndSend(...)` | `<invoke>` (Async JMS Adapter) | Dispatches fire-and-forget notification messages. |
| `ResponseEntity.ok(successResponse)` | `<reply>` | Sends the final response callback payload to the client. |

---

## 📋 Large Order Workflow Execution Sequence

When a client submits an order exceeding **$10,000**, the simulator steps through the following sequence:

1.  **Orchestrator Start** [Sync JSON]: Client triggers `OrderBPELProcess` via REST.
2.  **Stock Check** [Sync JSON]: BPEL queries the mock Inventory Service to check item availability.
3.  **OSB SOAP Mediation** [Sync SOAP XML]: BPEL initiates a SOAP call via `SoapOSBConnector`. The OSB Pipeline intercepts, attaches WS-Security credentials, routes dynamically based on credit card brand (Visa vs. Amex), and returns a SOAP response envelope.
4.  **Dehydration Phase** [Stateful Async]: BPEL identifies that the order value exceeds the approval threshold. It stores process variables in the simulated database hydration store, halts the active thread, and returns a `PENDING_APPROVAL` reply.
5.  **Auditor Action** [Async Callback]: The auditor approves the task on the dashboard. BPEL rehydrates the instance state, loads variables, and resumes execution.
6.  **JMS Notification** [Async Queue]: BPEL publishes an order event to the queue and returns the final approved response.
7.  **Alert Dispatch** [Background Worker]: The JMS Consumer consumes the queue message asynchronously and outputs the confirmation log.

---

### 🔄 Replicated Producer-Consumer Architecture
To replicate the asynchronous messaging queue, the application supports two execution paths:
- **ActiveMQ Broker Mode (Docker Compose)**: A real JMS producer-consumer setup. The BPEL process publishes messages to `OrderNotificationQueue` using `JmsTemplate`, and `@JmsListener` in `NotificationJMSListener.java` consumes and logs the messages.
- **In-Memory Fallback Broker Mode**: If ActiveMQ is offline, a local fallback `InMemoryJMSBroker.java` takes over. It uses a Java `BlockingQueue` and a background daemon thread (`InMemory-JMS-Consumer-Thread`) to replicate the asynchronous producer-consumer relationship with a simulated network delay, logging queue publications and consumptions to the dashboard in real time.

### 🌐 REST (RestTemplate) vs. SOAP Integration Models
The application showcases two different architectural integration styles to connect client services to endpoints:

1. **REST (`RestTemplate`) Model (Used for Inventory Check)**:
   - **How it works**: The client (BPEL) sends a lightweight, stateless JSON request payload directly to `/api/legacy/inventory/check` using Spring's `RestTemplate.postForObject()`.
   - **Serialization**: The request/response are serialized/deserialized automatically from/to Java Objects to JSON string format by Spring's built-in Jackson parser.
   - **Metadata/Protocols**: Bounded by HTTP protocol methods (GET/POST) and headers, with no formal enterprise contract (WSDL) or security metadata wrapping the request body itself.

2. **SOAP (`SoapOSBConnector`) Model (Used for Payment Routing)**:
   - **How it works**: The client (BPEL) uses the `SoapOSBConnector` to format a structured SOAP XML 1.1 request body, embedding custom security metadata (`wsse:Security` UsernameToken). It executes an HTTP POST to `/api/osb/payment/soap`.
   - **Serialization**: Manual XML construction and DOM parsing (`DocumentBuilderFactory`) are executed to build and inspect the message body.
   - **Metadata/Protocols**: Formally structured around the SOAP specification (`soapenv:Envelope`, `soapenv:Header`, `soapenv:Body`), carrying explicit payload namespaces (`http://oracle.com/soa/payment`) and custom WS-Policy tokens.

#### 📊 Architectural Differences Matrix

| Feature / Aspect | REST (`RestTemplate` Approach) | SOAP (`SoapOSBConnector` Approach) |
| :--- | :--- | :--- |
| **Data Format** | JSON (JavaScript Object Notation) - Lightweight, simple text. | XML (Extensible Markup Language) - Rigid, self-describing, verbose. |
| **Contract / Schema** | Implicit (often JSON Schema or OpenAPI, not strictly enforced at transport level). | Explicit (WSDL / XSD schemas define strict namespaces and elements). |
| **Security Mechanism** | Typically token-based (OAuth2, JWT) passed in HTTP headers. | WS-Security (UsernameToken, Encryption, Signing) embedded within the XML SOAP Header. |
| **Client Implementation** | Highly abstraction-focused. Spring's `RestTemplate` handles serialization behind the scenes. | Low-level/Envelope-focused. Requires creating a SOAP envelope, configuring headers, and parsing DOM Nodes. |
| **Orchestrator Context** | Typically utilized for microservice-to-microservice calls or REST adapters. | Standard for enterprise middleware integration (OSB Pipeline virtual proxies and BPEL imports). |

---

## 🚀 Step-by-Step Guide to Run the Application

### Step 1: Set Up Your Java 8 Environment
Since the application is compiled for Java 8 compatibility, make sure your terminal is configured with JDK 8.
1. Check your current active Java version:
   ```powershell
   java -version
   ```
2. If your system defaults to a newer JDK (e.g. JDK 11, 17, or 24), configure your shell session to use Java 8 by pointing your `JAVA_HOME` to your JDK 8 installation directory:
   ```powershell
   # Windows PowerShell Example:
   $env:JAVA_HOME = "C:\Program Files\Java\jdk1.8.0_xxx"
   $env:Path = "$env:JAVA_HOME\bin;" + $env:Path
   ```

### Step 2: Boot Up ActiveMQ (Optional but Recommended)
Start the ActiveMQ message queue using Docker Compose:
```powershell
docker-compose up -d
```
*   **Verify ActiveMQ Broker**: Access the broker control center at [http://localhost:8161](http://localhost:8161) (Credentials: `admin`/`admin`).
*   **ActiveMQ Fallback Mode**: If Docker Desktop is not running, **do not worry!** The Spring Boot application is built to be resilient. If it cannot connect to ActiveMQ on startup or during simulations, it will log a warning indicating that the JMS message dispatch was bypassed, and the order simulation will continue executing successfully.

### Step 3: Compile and Launch the 4 Distributed Applications
This application is structured as a Maven Multi-Module project. First, build all projects from the parent root folder:
```powershell
mvn clean install
```

Now, launch each service in its own terminal window or background shell session:

*   **Terminal 1 - Legacy Backend** (Port `8080`):
    ```powershell
    mvn -pl legacy-backend spring-boot:run
    ```
*   **Terminal 2 - OSB Service Bus** (Port `8081`):
    ```powershell
    mvn -pl osb-service-bus spring-boot:run
    ```
*   **Terminal 3 - BPEL Orchestrator** (Port `8082` - Central GUI & Dashboard):
    ```powershell
    mvn -pl bpel-orchestrator spring-boot:run
    ```
*   **Terminal 4 - JMS Consumer** (Port `8083`):
    ```powershell
    mvn -pl jms-consumer spring-boot:run
    ```

### Step 4: Access the Dashboard & Start Learning
Open your browser and navigate to the BPEL Orchestrator central server:
👉 **[http://localhost:8082/](http://localhost:8082/)**

You can now:
1. Submit test orders on the **Simulation Dashboard** to trigger the BPEL flow.
2. Observe how requests hop across ports: `BPEL (8082) -> Inventory REST (8080) -> OSB SOAP (8081) -> Legacy Payment (8080) -> ActiveMQ (61616) -> JMS Consumer (8083)`.
3. Approve/Reject high-value orders in the **Human Task** simulation card.
4. Select nodes in the simulator log and click **Sync with XML Source** to highlight the corresponding code in the **SOA XML Explorer** tab.
5. Review the **Concepts** and **OSB vs. BPEL Matrix** tabs, and test your knowledge with the **Interactive Quiz**.

---

## 📂 Codebase Mappings

The dashboard features a **Sync with XML Source** capability. When the simulation steps through a node, you can click sync to view the actual Oracle SOA XML code in the **SOA XML Explorer** tab:
- **composite.xml**: SOA composite assembly linking references.
- **OrderOrchestration.bpel**: BPEL Process flow activities (Sequence, Invoke, If, HumanTask).
- **PaymentPipeline.pipeline**: OSB request/response pipes, transformations, and routing nodes.
- **PaymentProxy.proxy**: OSB proxy endpoints.
- **WSDLs**: SOAP definitions for legacy interfaces.
- **Java SOAP Integrators**:
  - `SoapOSBConnector.java`: BPEL client connector building and sending SOAP 1.1 request envelopes.
  - `PaymentOSBController.java`: Inbound OSB controller listening on `/api/osb/payment/soap`, parsing XML inputs, and marshaling SOAP response envelopes.

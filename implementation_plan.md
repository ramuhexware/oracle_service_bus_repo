# Implementation Plan: Distributed OSB & BPEL Multi-Module Application

This plan outlines the refactoring of our monolithic learning application into a **Maven Multi-Module Project** consisting of four separate, decoupled Spring Boot applications. This mirrors a real enterprise SOA topology where BPEL, OSB, legacy services, and messaging consumers are isolated components running on different JVMs and ports.

---

## Proposed Architecture

We will structure the project into 4 independent modules under a single parent directory, communicating over HTTP (REST), SOAP (XML), and JMS (ActiveMQ):

```
oracle_service_bus/
├── pom.xml (Parent POM)
├── docker-compose.yml (ActiveMQ Broker)
├── legacy-backend/ (Port 8080)
│   ├── pom.xml
│   └── src/main/java/... (Inventory & Payment SOAP Services)
├── osb-service-bus/ (Port 8081)
│   ├── pom.xml
│   └── src/main/java/... (OSB Proxy, Pipelines, XML transforms)
├── bpel-orchestrator/ (Port 8082)
│   ├── pom.xml
│   ├── src/main/java/... (BPEL sequence, Dehydration, Central Logger)
│   └── src/main/resources/static/ (Web UI, styles.css, app.js)
└── jms-consumer/ (Port 8083)
    ├── pom.xml
    └── src/main/java/... (Asynchronous JMS Listener)
```

### 1. Centralized Log Reporting
Since the applications run in separate processes, they cannot share an in-memory Java log list. We will implement **Centralized Logging**:
*   The `bpel-orchestrator` (port `8082`) will expose a REST endpoint: `POST /api/order/logs/add`.
*   The other modules (`legacy-backend`, `osb-service-bus`, `jms-consumer`) will use a helper class (`DistributedLoggerClient`) to push execution traces to this endpoint via `RestTemplate`.
*   The dashboard UI will poll `bpel-orchestrator` for the combined log trace, maintaining the live-visualizer dashboard.

---

## Proposed Changes

### Parent Project Config
#### [MODIFY] [pom.xml](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/pom.xml)
- Change packaging from `jar` to `pom`.
- Declare `<modules>` block listing the 4 sub-modules.
- Define dependency management for version consistency.

### 1. Legacy Backend Application (Port 8080)
#### [NEW] [pom.xml](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/legacy-backend/pom.xml)
#### [NEW] [LegacyBackendApplication.java](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/legacy-backend/src/main/java/com/oracle/soa/learninghub/legacy/LegacyBackendApplication.java)
#### [NEW] [application.properties](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/legacy-backend/src/main/resources/application.properties)
- Configure application to run on port `8080`.
- Expose `/api/legacy/inventory/check` and `/api/legacy/payment/process`.
- Add REST log client to post traces to the BPEL server.

### 2. OSB Service Bus Application (Port 8081)
#### [NEW] [pom.xml](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/osb-service-bus/pom.xml)
#### [NEW] [OsbApplication.java](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/osb-service-bus/src/main/java/com/oracle/soa/learninghub/osb/OsbApplication.java)
#### [NEW] [application.properties](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/osb-service-bus/src/main/resources/application.properties)
- Configure application to run on port `8081`.
- Expose SOAP receiver `/api/osb/payment/soap`.
- Maintain proxy routing logic, WS-Security validation, XSLT mock headers, and outbound routing.

### 3. BPEL Orchestrator Application (Port 8082)
#### [NEW] [pom.xml](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/bpel-orchestrator/pom.xml)
#### [NEW] [BpelApplication.java](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/bpel-orchestrator/src/main/java/com/oracle/soa/learninghub/bpel/BpelApplication.java)
#### [NEW] [application.properties](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/bpel-orchestrator/src/main/resources/application.properties)
- Configure application to run on port `8082`.
- Expose `/api/order/submit` and `/api/order/tasks/*`.
- Expose central logger endpoints: `POST /api/order/logs/add`, `GET /api/order/logs`, and `/api/order/logs/clear`.
- Host all static web content (`index.html`, `styles.css`, `app.js`, `xml-definitions.js`).
- Update `SoapOSBConnector` and REST calls to point to port `8081` (OSB) and port `8080` (Inventory).

### 4. JMS Consumer Application (Port 8083)
#### [NEW] [pom.xml](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/jms-consumer/pom.xml)
#### [NEW] [JmsConsumerApplication.java](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/jms-consumer/src/main/java/com/oracle/soa/learninghub/jms/JmsConsumerApplication.java)
#### [NEW] [application.properties](file:///c:/ramu/Project_Assignment/RapidX/FreddeMac_Project_RapidX/oracle_service_bus/jms-consumer/src/main/resources/application.properties)
- Configure application to run on port `8083`.
- Configure `@JmsListener` to connect to ActiveMQ broker.
- Forward log messages to BPEL logger on port `8082`.

### Cleanup Monolith Files
- Delete old monolithic source directories and duplicate target folders.

---

## Verification Plan

### Automated Build Verification
1. Run `mvn clean package` at the root folder to verify that all 4 sub-modules compile and package successfully on Java 8.

### Run & Manual Verification
We will start the four services on their designated ports:
*   `legacy-backend` on port `8080`
*   `osb-service-bus` on port `8081`
*   `bpel-orchestrator` on port `8082`
*   `jms-consumer` on port `8083`

We will open the dashboard at `http://localhost:8082` and submit standard/large orders to verify that logs and network messages flow successfully across all four distinct processes.

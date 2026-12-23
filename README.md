# ABSLI Policy Service — DevSecOps Module 07 PoC

Demo Spring Boot microservice built for the **ABSLI DevSecOps PoC (Module 07: Identity, Signing & Provenance)**.

## Tech Stack
- **Spring Boot** 4.2.1 (Web MVC, Validation, Actuator)
- **Java** 21
- **Maven** (with Maven Wrapper)
- **Docker** (multi-stage, non-root runtime image)

## Project Structure
```text
src/main/java/com/absli/poc/policy/
├── PolicyServiceApplication.java
├── controller/PolicyController.java
├── service/PolicyService.java
├── model/Policy.java
├── dto/
│   ├── AppInfoResponse.java
│   └── CreatePolicyRequest.java
└── exception/
    ├── GlobalExceptionHandler.java
    └── PolicyNotFoundException.java
```

## API Endpoints
| Method | Path | Description |
|---|---|---|
| `GET` | `/actuator/health` | Health / readiness check |
| `GET` | `/actuator/info` | Application metadata |
| `GET` | `/api/v1/info` | App info & safe secret-injection status (`secretConfigured: true/false`) |
| `GET` | `/api/v1/policies` | List all sample policies |
| `GET` | `/api/v1/policies/{policyNumber}` | Get a single policy (e.g., `ABSLI-1001`) |
| `POST` | `/api/v1/policies` | Create a new policy (validated JSON body) |

### Sample `POST /api/v1/policies` body
```json
{
  "holderName": "Rohan Verma",
  "planName": "DigiShield Plan",
  "sumAssured": 10000000
}
```

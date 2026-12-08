# Banking API Gateway

The gateway is the client-facing entry point for the banking demo. It uses Spring Cloud Gateway with WebFlux to route requests, validate bearer JWTs, and propagate trace context to the backend services. It does not own banking data or business logic.

## Routes

The gateway listens on port `8080` by default and strips the first path segment before forwarding.

| Public path | Backend | Override |
| --- | --- | --- |
| `/auths/**` | Auth at `http://localhost:8081` | `AUTH_SERVICE_URL` |
| `/users/**` | User at `http://localhost:8082` | `USER_SERVICE_URL` |
| `/transaction/**` | Payment at `http://localhost:8083` | `PAYMENT_SERVICE_URL` |

`POST /auths/login`, `POST /auths/register`, and `/actuator/health` are public. Other requests require an `Authorization: Bearer <token>` header. The gateway passes downstream responses through unchanged, preserving the original `serviceId`. Errors created by the gateway use the shared `ApiResponse<T>` format with `serviceId: gateway-service`.

## Build and run

Use **JDK 21**, Maven, and the banking BOM, parent POM, and shared libraries. If working from sibling checkouts, follow the [local dependency build order](../banking-common-utils/docs/webflux-feature-rollout.md#local-build) first. The gateway uses **Spring Boot 4.0.5** and **Spring Cloud 2025.1.1**.

Set `JWT_SECRET` to the same value as auth (at least 32 UTF-8 bytes), then run from this repository:

```sh
mvn package
java -jar target/banking-api-gateway-0.0.1-SNAPSHOT.jar
```

Route and timeout defaults are in [application.yml](src/main/resources/application.yml). Start the corresponding backend to exercise a route. The gateway tests cover authentication errors, downstream response forwarding, trace propagation, and an upstream disconnect.

## Logging

The gateway inherits the [shared logging defaults](../banking-common-utils/docs/logging.md). Application events go to `logs/gateway-service.log`; outbound HTTP proxy attempts go to `logs/gateway-service-downstream.log`. The `container` profile emits both categories as JSON on stdout and moves the readable files to `/var/log/banking`.

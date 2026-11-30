# System overview

## Web application

```mermaid
flowchart LR
    Reader[Reader or administrator] -->|HTTPS at the edge| SPA[React SPA and Nginx gateway]
    SPA -->|JSON and bearer token| API[Spring Boot API]
    SPA -->|Authorization Code and PKCE| IDP[Auth0]
    API -->|HTTPS discovery and keys| IDP
    API -->|JPA transactions and Flyway| DB[(MySQL)]
```

The API owns authorization, stock, and data integrity. Public catalog routes can be used anonymously. The SPA stores access tokens in memory and leaves elevated access decisions to Spring Security. See the [authorization flow](../security/authentication-and-authorization.md) and [database ER diagram](../database/schema-design.md).

## Compose service topology

```mermaid
flowchart LR
    Browser[Browser] -->|Loopback 4173 or trusted TLS edge| FE
    subgraph Web[Compose web network]
        FE[Frontend Nginx]
        BE[Backend Spring Boot]
        FE -->|Internal API port 8080| BE
    end
    subgraph Data[Compose internal database network]
        DB[(MySQL 8.4)]
        Disk[(library-db-v84 volume)]
        BE -->|JDBC with TLS| DB
        DB --> Disk
    end
```

Only the frontend publishes a host port. Compose health dependencies wait for the database and then the application. The Playwright override adds a temporary HTTPS issuer and a loopback TLS gateway outside the production images. [Runtime details](../deployment/docker-and-ci.md)

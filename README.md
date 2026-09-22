# URL Shortener

A production-style URL Shortener built with **Spring Boot 3.x**, **PostgreSQL**, **Redis**, **JWT Auth**, and **Thymeleaf**.

## Tech Stack
| Layer | Technology |
|---|---|
| Framework | Java 17 + Spring Boot 3.2 |
| Persistence | Spring Data JPA + PostgreSQL |
| Caching | Redis (Spring Data Redis) |
| Auth | Spring Security + JWT |
| Rate Limiting | Bucket4j |
| Frontend | Thymeleaf |
| Monitoring | Spring Actuator + Micrometer/Prometheus |
| Testing | JUnit 5 + Mockito + Testcontainers |

## Quick Start

### Prerequisites
- Java 17+
- Maven 3.9+
- Docker + Docker Compose

### 1. Start infrastructure (Postgres + Redis)
```bash
docker-compose up -d postgres redis
```

### 2. Run the application
```bash
mvn spring-boot:run
```

App runs at: http://localhost:8080

### Run with full Docker stack
```bash
mvn package -DskipTests
docker-compose --profile full up --build
```

## API Endpoints

| Method | Path | Description | Auth |
|---|---|---|---|
| `POST` | `/api/auth/register` | Register user | No |
| `POST` | `/api/auth/login` | Login (returns JWT) | No |
| `POST` | `/api/shorten` | Shorten a URL | Optional |
| `GET` | `/{shortCode}` | Redirect to original URL | No |
| `GET` | `/api/stats/{shortCode}` | View click stats | No |
| `DELETE` | `/api/url/{shortCode}` | Delete a URL | Yes (owner) |
| `GET` | `/api/my-urls` | List user's URLs | Yes |
| `GET` | `/actuator/health` | Health check | No |
| `GET` | `/actuator/metrics` | Metrics | Admin |

## Project Structure
```
src/main/java/com/urlshortener/
  ├── controller/        # REST + Web (Thymeleaf) controllers
  ├── service/           # Business logic
  ├── repository/        # Spring Data JPA repos
  ├── model/             # JPA entities
  ├── dto/               # Request/response DTOs
  ├── config/            # Redis, Security, Metrics config
  ├── filter/            # JWT auth + Rate limit filters
  └── exception/         # Custom exceptions + global handler
```

## Running Tests
```bash
mvn test
```
> Integration tests require Docker (Testcontainers spins up Postgres automatically).

---

<p align="center">
  <b>Developed by Aman Kumar Yadav | <a href="https://github.com/Aman-K-Y">Aman-K-Y</a></b>
</p>

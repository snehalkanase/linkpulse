# linkpulse

Multi-tenant URL shortener with click analytics. Spring Boot 3.5, Java 21, PostgreSQL 18, Flyway.

## Run locally

Requirements: JDK 21 and Docker.

```bash
cp .env.example .env        # adjust DB_PORT if 5432 is taken
docker compose up -d        # Postgres 18, Redis 7 and Mailpit
./mvnw spring-boot:run      # starts with the dev profile on http://localhost:8080
```

On Windows PowerShell use `copy .env.example .env` and `.\mvnw.cmd spring-boot:run`.

The dev profile loads demo data (organization `Demo Organization`, logins `admin@demo.linkpulse.local` /
`user@demo.linkpulse.local`, password `demo1234`, short links `demo-spring`, `demo-pg`,
`demo-paused`, `demo-expired`). It comes from `src/main/resources/db/dev-data/` and is never
loaded outside the dev profile.

Using a Postgres you already have instead of Docker: set `DB_URL`, `DB_USERNAME` and `DB_PASSWORD` in `.env`.

API docs: http://localhost:8080/swagger-ui.html (dev profile only)

Apart from short links, login, sign-up, resetting a password, confirming an email address and accepting an invitation, the API needs an access token. `POST /api/v1/auth/login`
returns one as `token`; send it as `Authorization: Bearer <token>`.

Emails are not delivered in development. Mailpit catches them; read them at http://localhost:8025.

A new account can't create links until its email address is confirmed: send the token from the email to
`POST /api/v1/auth/verify-email` as `{"token":"..."}`. The demo accounts are already confirmed.

## Configuration

All settings come from environment variables (see `.env.example`). The dev profile also reads
`.env`; in production set them in the environment and use `SPRING_PROFILES_ACTIVE=prod`, which
refuses to start if any is missing.

| Variable | Purpose |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Database connection (dev falls back to the docker-compose defaults) |
| `APP_BASE_URL` | Public URL of the web app (default `http://localhost:3000`). No other website may call the API from a browser |
| `SHORT_BASE_URL` | Base URL in front of short codes, e.g. `https://lnkp.ls` |
| `JWT_PRIVATE_KEY` | RSA private key (PEM, 2048+ bits) that signs access tokens; how to create one is in `.env.example`. Line breaks may be written as `\n`. Optional in dev, where a new key is made at every start |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | SMTP server that sends the emails, always over STARTTLS (port 587 by default). Dev uses Mailpit and reads only `MAIL_PORT` |
| `MAIL_FROM` | Sender of the emails, e.g. `Linkpulse <no-reply@example.com>` |
| `PORT` | HTTP port (default 8080) |
| `SERVER_TOMCAT_REMOTEIP_INTERNALPROXIES` | Optional regex of load-balancer addresses trusted to set `X-Forwarded-For`. Default: private and loopback ranges. Clients' own `X-Forwarded-For` values are never trusted. |

## Errors

Every error response is an RFC 9457 problem document (`application/problem+json`):

```json
{"type":"about:blank","title":"Not Found","status":404,"detail":"Link not found with id: ...","instance":"/api/v1/links/..."}
```

Services throw the exceptions in `com.linkpulse.shared.exception` (`NotFoundException`, `ConflictException`,
`GoneException`, ...) and `GlobalExceptionHandler` maps them to 400/401/403/404/409/410/429,
database constraint errors to 400/409, and an unreachable database or mail server to 503.

## Tests

```bash
./mvnw verify
```

Tests run against a real Postgres 18 started by Testcontainers, so Docker must be running.
GitHub Actions runs the same command on every push to `main` and on pull requests.

## Database migrations

Schema changes go in a new `src/main/resources/db/migration/V<n>__description.sql`.
Never edit a migration that has already been applied anywhere.

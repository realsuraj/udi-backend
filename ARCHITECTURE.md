# Backend architecture

Run Maven at the root of `udi-backend`. The parent builds one executable Spring Boot application. Each business module compiles without the other two on its classpath.

| Module | Responsibility |
| --- | --- |
| `udi-shared` | Principal, role checks, shared session contract and route constants. No Spring dependencies. |
| `udi-platform` | Authentication, audit, backups, notifications, shared storage and configuration. |
| `udi-pick-and-mix` | Sales, products, kiosk locations, inventory, promoters, attendance and incentives. |
| `udi-finance` | Imports, entries, dashboard queries and CSV exports. |
| `udi-tnv-tracker` | Travel and visibility activities, masters, photos and counters. |
| `udi-bootstrap` | Application entry point, Flyway migrations, runtime resources, regression and architecture tests. |

## Adding a feature

1. Choose the business module that owns the change. Place framework-independent policy and value types under a feature's `domain` package.
2. Define the operation as a use case interface. Use records for stable request and result shapes. Keep existing API names, statuses, error messages and headers compatible with clients.
3. Constructor-inject the use case into a REST controller. Keep servlet details there. Pass authenticated identity into the use case.
4. Put transaction boundaries around operations that must succeed together. Use a repository interface for persistence. Keep SQL, locking, and PostgreSQL-specific operations in the JDBC adapter.
5. Add a domain or use case test and a regression test for the HTTP contract. Run the PostgreSQL suite for database changes.

Sale creation uses `CreateSaleUseCase`, `CreateSaleService`, `SaleOrder` and `JdbcSaleRepository`. Finance reads use `FinanceQueryUseCase` and `FinanceReadRepository`. Tracker writes use `TrackerUseCase` and `TrackerRepository`. These are starting points for new work.

## Migration status

ArchUnit checks constructor dependencies for all REST controllers, bans controller JDBC access, checks domain isolation and enforces selected service boundaries. Maven isolates the three business modules. Many existing classes retain the package `com.kiosk.backend` to preserve package-private access. Legacy services including catalog administration, finance import processing and attendance evidence still contain SQL. Some contracts retain maps and Spring-specific types. Extract those boundaries alongside their regression tests when changing those features.

## Building and testing

- Run `mvn test` for the default suite.
- Run `mvn verify` to test and package `udi-bootstrap/target/kiosk-backend-1.0.0.jar`.
- Run `mvn spring-boot:run` from the backend root. Only bootstrap starts a server. The Maven plugin uses the backend root as its working directory so the local profile can load the workspace env file.
- Run `java -jar udi-bootstrap/target/kiosk-backend-1.0.0.jar` from the same directory to start the packaged application.

For the complete PostgreSQL suite, follow [local testing](LOCAL-DEVELOPMENT.md). Use a disposable local PostgreSQL instance with a role allowed to create databases. Set `KIOSK_NATIVE_RESTORE_TEST=true` and put matching PostgreSQL client utilities on PATH to include native backups. Run `mvn "-Dkiosk.finance.postgres.test=true" verify`. The startup test creates a temporary database, starts the server on a random loopback port and checks `/healthz`.

Place new numbered SQL migrations under `udi-bootstrap/src/main/resources/db/migration`. Keep existing migrations unchanged.

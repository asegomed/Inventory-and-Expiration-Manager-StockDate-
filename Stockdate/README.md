# StockDate

StockDate is a Spring Boot web application for tracking food inventory batches
and their expiration dates. The frontend is served by Spring Boot, and batch
data is stored in the local SQLite database `stockdate.db`.

## Requirements

- JDK 17 or later (Gradle itself also needs Java 17+ to run).
- Gradle is provided by the included Wrapper.
- Internet access may be required on first launch to download Gradle and
  project dependencies.

## Run the application

Open a terminal in this directory (the one containing `settings.gradle`) and
run:

```text
Windows:     start.bat
macOS/Linux: sh ./start.sh
```

The application starts at `http://localhost:8080` and attempts to open the
address in the default browser. If it does not open automatically, navigate
there manually. Stop the application with `Ctrl+C`.

## Build, tests and code quality

```text
Windows:     gradlew.bat build
macOS/Linux: sh ./gradlew build
```

`build` compiles the code and runs Checkstyle and PMD. The `src/test/` suite
includes an automated WCAG AA contrast check for the four
expiration-status badges, along with functional tests for login failures,
inventory operations, the expiration dashboard and monthly reports. JaCoCo
enforces at least 80% line coverage for the three core inventory, expiration
alert and report services during `check` and `build`.

The volunteer admin-route checks run with `build`; the API batch-save timing
check is separate because timing depends on the machine:

```text
Windows:     gradlew.bat performanceTest
macOS/Linux: sh ./gradlew performanceTest
```

`scripts/verify_availability.py` monitors `/actuator/health` for eight hours
by default, writes every probe to a CSV, and exits unsuccessfully below 99%.
For example:

```text
python scripts/verify_availability.py --url http://localhost:8080/actuator/health
```

`scripts/verify_portable_jar.py` and `scripts/verify_crash_atomicity.py`
exercise a packaged executable JAR using a temporary SQLite database. The
GitHub Actions workflow runs both checks on Windows, macOS, and Linux. The
crash check uses only the `fault-injection` Spring profile; do not use that
profile for a normal application run.

| Tool | Configuration | Report (Windows) |
|---|---|---|
| Checkstyle | `config/checkstyle/checkstyle.xml` | `build/reports/checkstyle/main.html` |
| PMD | `config/pmd/ruleset.xml` | `build/reports/pmd/main.html` |

On Windows the `build/` folder is placed under
`%LOCALAPPDATA%\Stockdate\Stockdate\build`; elsewhere Gradle uses its normal
`build/` directory.

## Pages

- `/` and `/main.html`: home dashboard with batch totals, upcoming expirations,
  the nearest expiration, and a banner listing expired batches that need review.
- `/products.html`: searchable product list and form to add or edit batches.
  Use the **Main menu** button to return to the dashboard.
- `/movements.html`: recorded stock entries and adjustments with user and time.
- `/dispatch.html`: dispatch units from active stock with FEFO checks.
- `/admin/discards.html`: admin-only page to record stock write-offs.
- `/admin/reports.html`: admin-only monthly movement and waste report with CSV export.
- `/index.html`: login page.

The first startup creates an `admin` account if the database has no users.
The default password is `ChangeMe123!`; change it for your environment with
`STOCKDATE_ADMIN_PASSWORD` (and optionally `STOCKDATE_ADMIN_USERNAME`) before
starting the application. The password is stored as a BCrypt hash. The default
account is only created when there are no existing users.

All pages and API routes require a signed-in session except the login page,
static CSS/JavaScript, the CSRF-token endpoint, and `/actuator/health`.
Sessions expire after 45 minutes of inactivity. Routes under `/api/admin/`
require the `ADMIN` role. Admins can manage accounts at `/admin/users.html`.

## REST API

| Method | Endpoint | Purpose |
|---|---|---|
| `GET` | `/api/inventory` | Search active batches with optional `q`, `categoryId` and `status` filters; ordered by expiration date |
| `POST` | `/api/inventory` | Register a batch |
| `PUT` | `/api/inventory/{id}` | Update an existing batch |
| `DELETE` | `/api/inventory/{id}` | Mark a batch inactive and keep its history (204, or 404 if missing) |
| `GET` | `/api/dashboard` | Dashboard summary: count per tier, pinned batches (Expired and Red) and next batch to expire |
| `GET` | `/api/movements` | Stock movement history with batch, user, type, quantity and timestamp |
| `POST` | `/api/inventory/{id}/dispatch` | Dispatch units from a batch (FEFO protected; authenticated) |
| `POST` | `/api/admin/discards` | Discard units from a batch with a reason (admin only) |
| `GET` | `/api/admin/reports/monthly?month=YYYY-MM` | Monthly movement totals and waste rate (admin only) |
| `GET` | `/api/admin/reports/monthly.csv?month=YYYY-MM` | Download the monthly report as CSV (admin only) |
| `GET` | `/api/admin/users` | List users (admin only) |
| `POST` | `/api/admin/users` | Create a user (admin only) |
| `PUT` | `/api/admin/users/{id}` | Edit a user, role, active state or password (admin only) |
| `GET` | `/actuator/health` | Application health check |

Invalid batch data returns HTTP 400; updating or deleting a missing batch
returns HTTP 404. Every batch is returned with `daysUntilExpiration`, a `status`
(`EXPIRED`, `RED`, `YELLOW` or `GREEN`) and `dispatchable` (`false` for a
use-by batch that has already expired).

The tier thresholds are configured in `application.properties`:

```properties
stockdate.alert.red-days=7
stockdate.alert.yellow-days=14
```

## Architecture

The application follows a layered architecture. Java sources are in
`src/main/java/stockdate/`:

```text
src/main/
├── java/stockdate/
│   ├── config/                   # Security, browser launcher
│   ├── persistence/
│   │   ├── converter/            # LocalDate <-> ISO text for SQLite
│   │   ├── entity/               # JPA entities (tables)
│   │   └── repository/           # Spring Data JPA repositories
│   ├── presentation/
│   │   ├── controller/           # REST controllers and error handler
│   │   └── dto/                  # Request and response objects
│   └── service/                  # Business logic
│       ├── factory/              # Factory pattern
│       ├── observer/             # Observer pattern
│       └── strategy/             # Strategy pattern
└── resources/
    ├── static/                   # HTML, CSS and JavaScript
    ├── application.properties
    └── schema.sql
```

- `presentation/controller/` receives HTTP requests and delegates to services.
  It only exchanges DTOs, never entities.
- `service/` contains the business rules (validation, expiration status,
  dashboard summary).
- `persistence/` maps Java objects to the SQLite database through Spring Data
  JPA. `schema.sql` creates the tables; Hibernate schema generation is
  disabled (`ddl-auto=none`).
- `config/SecurityConfig.java` protects application routes with session-based
  Spring Security, CSRF protection and admin-only route authorization.

## Design patterns

| Pattern | Files | Role |
|---|---|---|
| **Observer** | `service/observer/Observer.java`, `InventoryManager` (subject), `ExpirationAlertService` (observer) | After a batch is registered, updated or deleted, `InventoryManager` notifies its observers. `ExpirationAlertService` invalidates its cached dashboard asynchronously (`@Async`); the summary is also rebuilt when the date changes. |
| **Strategy** | `service/strategy/Strategy.java`, `UseByStrategy`, `BestBeforeStrategy` | Rules that depend on the date type: whether a past date is accepted and whether an expired batch can be dispatched. |
| **Factory** | `service/factory/Factory.java` | Single place that selects the strategy for a date type and creates `BatchEntity` and `BatchDTO` objects (days left, tier and `dispatchable`). |

## Current status

Implemented:

- Batch registration, editing, deletion and listing (UC-02, partly UC-03).
- Dashboard summary endpoint with cache, an expired-stock alert, and an explicit
  retryable error state that hides unavailable counts (UC-05).
- The expired-stock banner lists each expired batch with its product, quantity,
  location, and expiration date.
- Login with BCrypt password hashing, a bootstrap admin account, session
  timeout and admin-route authorization (UC-01).
- Admin user management: create accounts, edit full names and roles, reset
  passwords, and deactivate accounts while protecting the last active admin
  (UC-08).
- Stock-entry movement history with user and timestamp, UUID batch IDs, and
  soft deactivation that preserves batch and movement history.
- Batch changes and their ENTRY, ADJUSTMENT, DISPATCH, DISCARD or deactivation
  movements are saved together in transactional service operations.
- Category endpoints return response DTOs rather than persistence entities.
- Past best-before batch registration or editing requires confirmation that
  the food is still in good condition; past use-by dates remain rejected.
- FEFO dispatch with required override reasons, and admin-only discard
  recording with a required reason (UC-04 and UC-06).
- Database-backed inventory search by product, category or storage location,
  with category and expiration-status filters and a clear no-results message (UC-03).
- Admin monthly reports with movement totals, a chart and CSV export (UC-07).
  Waste rate is discarded units divided by dispatched plus discarded units;
  it is shown as N/A when there are no outgoing units.
- Status badges use text labels and colors that meet the WCAG AA 4.5:1 normal
  text contrast target, checked by `StatusBadgeContrastTest`.
- Observer, Strategy and Factory design patterns.
- Build and static checks with Checkstyle and PMD. The test sources have
  been removed, so the configured Gradle test task currently has no tests to run.

## Local data

The SQLite database is `stockdate.db` in this project directory. Keep it when
backing up or moving the application if its inventory data should be retained.

See [`docs/explicacion.md`](docs/explicacion.md) for a detailed guide to the
project folders and files.

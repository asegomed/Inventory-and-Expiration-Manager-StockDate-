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

`build` compiles the code, runs the test suite and runs Checkstyle and PMD.
To run only the verification steps, use `gradlew check`.

The `src/test/` suite has 55 automated tests in 13 classes:

| Level | What it checks | Test classes |
|---|---|---|
| Unit | Business rules with mocked repositories: stock arithmetic, FEFO, date rules, status tiers, waste rate, user rules | `InventoryManagerTest`, `UserServiceTest`, `FactoryTest`, `ReportServiceTest`, `ExpirationAlertServiceTest`, `DashboardDateChangeTest`, `StatusBadgeContrastTest` |
| Integration | Controllers, Spring Security, JPA and SQLite through real HTTP requests: status codes, roles, CSRF and the rows saved | `InventoryApiTest`, `AdminRouteSecurityTest`, `DeactivatedAccountLoginTest`, `InventoryFilterAndCategoryTest`, `DatabaseErrorHandlingTest`, `LegacyDatabaseMigratorTest` |

JaCoCo enforces at least 80% line coverage for `InventoryManager`,
`ExpirationAlertService` and `ReportService` during `check` and `build`; at
the end of Phase 3 they are at 99%, 100% and 100%. The PMD ruleset also
includes the `CognitiveComplexity`, `NPathComplexity`,
`AvoidCatchingGenericException` and `ExceptionAsFlowControl` rules added in
Phase 3, so a build with a new violation of those rules fails.

The API batch-save timing check is separate because timing depends on the
machine:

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
exercise a packaged executable JAR using a temporary SQLite database. Build
the JAR with `gradlew bootJar` before running them. The crash check uses the
`fault-injection` Spring profile; do not use that profile for a normal
application run.

### Continuous integration

The GitHub Actions workflow
[`.github/workflows/nfr-verification.yml`](../.github/workflows/nfr-verification.yml)
runs on every push to `main` and on every pull request, on Windows, macOS and
Linux with Java 17. It runs `gradlew build` (tests, JaCoCo coverage rule, PMD
and Checkstyle), then the portable JAR smoke test and the crash-atomicity
check, and uploads the reports as build artifacts.

### Load test (NFR-PERF-01)

The load test uses a separate database, so the real `stockdate.db` is never
touched:

```text
python scripts/seed_load_test_data.py
gradlew bootRun --args="--spring.datasource.url=jdbc:sqlite:loadtest/loadtest.db?foreign_keys=on --stockdate.browser.open=false"
jmeter -n -t loadtest/stockdate-search.jmx -l loadtest/results-5-users.jtl -e -o loadtest/report-5-users
```

The seed script creates 10,000 batches in `loadtest/loadtest.db`. The JMeter
plan (Apache JMeter 5.6.3) logs each virtual user in once and then repeats a
product search, a status filter and the dashboard. Change the load with
`-Jthreads=25 -Jduration=120 -Jrampup=20`; the host, port, user and password
can be changed with `-Jhost`, `-Jport`, `-Juser` and `-Jpassword`.

The results of the Phase 3 runs are kept in `loadtest/` as evidence:
`results-<N>-users.jtl` (raw JMeter results) and `report-<N>-users/` (HTML
report; open its `index.html`, the figures are in `statistics.json`) for 5, 25,
50, 100, 250 and 500 users. `report-50-users` is the first 50-user run, which
was repeated as `report-50-users-b` (see the Phase 3 document, section 1.8).
`loadtest/loadtest.db` is the seeded database used in those runs.
`availability-results.csv` holds the 481 health checks of the 8-hour
availability run (NFR-REL-01).

| Tool | Configuration | Report (Windows) |
|---|---|---|
| Tests | `src/test/java/stockdate/` | `build/reports/tests/test/index.html` |
| JaCoCo | `build.gradle` | `build/reports/jacoco/test/html/index.html` |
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
- `/movements.html`: recorded stock movements (entries, adjustments, dispatches
  and discards) with user and time.
- `/dispatch.html`: dispatch units from active stock with FEFO checks.
- `/admin/discards.html`: admin-only page to record stock write-offs.
- `/admin/reports.html`: admin-only monthly movement and waste report with CSV export.
- `/admin/users.html`: admin-only account management.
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

Invalid batch data returns HTTP 400; updating, deleting or dispatching a
missing batch returns HTTP 404; a volunteer calling an admin route gets HTTP
403; and a database error returns HTTP 503 with a message saying that nothing
was saved. Every batch is returned with `daysUntilExpiration`, a `status`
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
│   ├── config/                   # Security, clock, browser launcher, startup database migration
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
- Older databases are upgraded at startup by `config/LegacyDatabaseMigrator`;
  if a step fails, the file is left exactly as it was.
- Build and static checks with Checkstyle and PMD.

Phase 3 (quality, testing and validation):

- 55 automated tests, all passing; 90% instruction and 79% branch coverage.
- 25 documented test cases (TC-01 to TC-25): 22 automated, 3 checked manually.
- Verified NFRs: search p95 of 23 ms with 5 users and 10,000 batches
  (NFR-PERF-01), batch save under 1 s (NFR-PERF-02), BCrypt passwords
  (NFR-SEC-01), 403 on every admin route for volunteers (NFR-SEC-02), 100%
  availability over 8 hours (NFR-REL-01), no half-saved batch after a crash
  (NFR-REL-02), Lighthouse accessibility score of 100 (NFR-USA-02), coverage
  (NFR-MAIN-01) and no PMD or Checkstyle errors (NFR-MAIN-02). The portable
  JAR (NFR-PORT-01) was verified on Windows only.
- Pending: Playwright browser tests, timed sessions with non-technical users
  (NFR-USA-01), and splitting `InventoryManager` into smaller services.

The full report is in
[`Information/StockDate_Phase3_Weeks_12_14_.pdf`](Information/StockDate_Phase3_Weeks_12_14_.pdf).

## Local data

The SQLite database is `stockdate.db` in this project directory. Keep it when
backing up or moving the application if its inventory data should be retained.

See [`docs/explicacion.md`](docs/explicacion.md) for a detailed guide to the
project folders and files.

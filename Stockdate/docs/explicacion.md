# StockDate Project Structure

This guide describes the folders and files of the StockDate project and what
each one does at the end of Phase 3. It is documentation, not application
source code, and is not required for the application to run. To build, run
and test the application, see the [README](../README.md).

## How the pieces work together

1. The user opens an HTML page. `styles.css` styles it and a page-specific
   JavaScript file handles the interaction.
2. The JavaScript sends HTTP requests to a Spring controller. State-changing
   requests carry the CSRF token.
3. The controller receives DTOs, never entities, and calls a service, which
   contains the business rules.
4. The service reads and writes the SQLite database through Spring Data JPA
   repositories and returns response DTOs.
5. `SecurityConfig` requires a signed-in session for every route except the
   login page and static files, and restricts admin routes to the `ADMIN` role.

## Project overview

```text
Stockdate/
├── config/
│   ├── checkstyle/checkstyle.xml         # Checkstyle rules
│   └── pmd/ruleset.xml                   # PMD rules
├── docs/
│   └── explicacion.md                    # This project structure guide
├── gradle/wrapper/                       # Gradle Wrapper files
├── Information/                          # Phase 1, 2 and 3 documents and the program guide
├── loadtest/
│   └── stockdate-search.jmx              # JMeter plan for NFR-PERF-01
├── scripts/                              # Python verification scripts (NFRs)
├── src/
│   ├── main/
│   │   ├── java/stockdate/               # Java package root
│   │   │   ├── config/                   # Security, clock, browser, startup migration
│   │   │   ├── persistence/
│   │   │   │   ├── converter/
│   │   │   │   ├── entity/
│   │   │   │   └── repository/
│   │   │   ├── presentation/
│   │   │   │   ├── controller/
│   │   │   │   └── dto/{request,response}/
│   │   │   ├── service/
│   │   │   │   ├── factory/              # Factory pattern
│   │   │   │   ├── observer/             # Observer pattern
│   │   │   │   └── strategy/             # Strategy pattern
│   │   │   ├── ExpirationDateType.java
│   │   │   └── StockdateApplication.java
│   │   └── resources/
│   │       ├── static/                   # HTML pages, css/ and js/
│   │       ├── application.properties
│   │       └── schema.sql
│   └── test/java/stockdate/              # Unit and integration tests
├── build.gradle
├── settings.gradle
├── gradlew / gradlew.bat
├── start.sh / start.bat / run.bat        # Application launchers
├── migrate-category.sql                  # Manual helper for an old category column
├── README.md
└── stockdate.db                          # Local SQLite database
```

The CI workflow is outside this folder, in
`../.github/workflows/nfr-verification.yml` (see [Continuous integration](#continuous-integration)).

## Application source: `src/main/java/stockdate`

Each Java folder matches its package (for example `service/` is
`package stockdate.service`).

- `StockdateApplication.java`: entry point. Starts Spring Boot and its web
  server, enables `@Async` (used by the Observer notification) and runs
  `LegacyDatabaseMigrator` before JPA starts.
- `ExpirationDateType.java`: the two date types, `USE_BY` and `BEST_BEFORE`.

### `config/`

- `SecurityConfig.java`: Spring Security. Form login at `/login` with the page
  `/index.html`, BCrypt password hashing, CSRF with a cookie token, logout,
  session expiry (`/index.html?expired`), a specific redirect for deactivated
  accounts (`/index.html?deactivated`) and the `ADMIN` role for `/admin/**`
  and `/api/admin/**`.
- `LegacyDatabaseMigrator.java`: upgrades databases created by older versions
  at startup (numeric batch IDs to UUIDs, the old category column, missing user
  columns, the old movement table). Each step is a separate method that runs
  inside a transaction, so an error halfway leaves the file exactly as it was
  (checked by `LegacyDatabaseMigratorTest`). Added in Phase 3 when the migration was moved out of
  `StockdateApplication` (static analysis, warning 1).
- `SqliteStatements.java`: small helpers for the migration. `runInTransaction()`
  commits the work or rolls it back, then restores auto-commit and foreign keys.
- `ClockConfig.java`: the `Clock` bean, the single source of "today" for the
  services, so tests can use a fixed date.
- `BrowserLauncher.java`: opens `http://localhost:8080` in the default browser
  after startup, or logs the address when no browser is available. Disabled
  with `stockdate.browser.open=false`.

### `presentation/`

The HTTP API layer. It only exchanges DTOs, never entities.

`controller/`:

| Controller | Routes | Delegates to |
|---|---|---|
| `InventoryController` | `GET/POST /api/categories`, `GET/POST /api/inventory`, `PUT/DELETE /api/inventory/{id}`, `POST /api/inventory/{id}/dispatch`, `GET /api/movements`, `GET /api/dashboard` | `InventoryManager`, `ExpirationAlertService` |
| `DiscardController` | `POST /api/admin/discards` (admin) | `InventoryManager` |
| `ReportController` | `GET /api/admin/reports/monthly` and `/monthly.csv` (admin) | `ReportService` |
| `AdminController` | `GET/POST /api/admin/users`, `PUT /api/admin/users/{id}` (admin) | `UserService` |
| `AuthController` | `GET /api/auth/csrf`, `GET /api/auth/me` | Spring Security |

`ApiExceptionHandler` turns service errors into a JSON `ApiError`:
`IllegalArgumentException` becomes HTTP 400, `NoSuchElementException` 404, and
`DataAccessException` 503 with the message "The database is not available
right now. Nothing was saved, please try again." (BUG-01, fixed in Phase 3).

`dto/request/`: `CreateBatchRequest` (also used to edit a batch, including the
past best-before confirmation), `CreateCategoryRequest`, `DispatchRequest`
(quantity and optional FEFO override reason), `DiscardRequest` (batch,
quantity and reason), `CreateUserRequest` and `UpdateUserRequest` (optional
new password). They use Bean Validation annotations.

`dto/response/`: `BatchDTO` (with `daysUntilExpiration`, the `ExpirationStatus`
tier `EXPIRED`/`RED`/`YELLOW`/`GREEN` and `dispatchable`), `CategoryDTO`,
`MovementDTO`, `DashboardDTO` (count per tier, pinned batches and next
expiration), `ReportDTO` (monthly totals and waste rate), `UserDTO` (without
the password hash) and `ApiError`.

### `service/`

- `InventoryManager.java`: core stock logic. Registers, edits and deactivates
  batches, manages categories, dispatches by FEFO (an earlier-expiring batch
  can only be skipped with a reason), discards with a reason and lists the
  movement history. Every write saves the batch change and its movement
  (`ENTRY`, `ADJUSTMENT`, `DISPATCH` or `DISCARD`) in one transaction, and
  observers are notified only after the commit. Each rule is a short private
  method (`requirePositiveQuantity`, `requireAvailableStock`,
  `checkFefoOrder`, `decreaseStock`...), the result of the Phase 3 refactoring.
- `ExpirationAlertService.java`: builds the dashboard summary and caches it.
  The cache is invalidated by a stock change (Observer) or by a new day.
- `ReportService.java`: parses a `YYYY-MM` month and calculates the movement
  totals and the waste rate: discarded / (dispatched + discarded), shown as
  N/A when there are no outgoing units.
- `UserService.java`: loads users for login, creates the bootstrap admin on
  the first start, and creates and edits accounts. An admin cannot deactivate
  their own account or change their own role, and the last active admin cannot
  be deactivated or demoted.
- `BatchWriteCheckpoint.java`: does nothing in normal use. With the
  `fault-injection` profile it writes a marker file and waits after a batch is
  saved, so `scripts/verify_crash_atomicity.py` can kill the process in the
  middle of the transaction.
- `observer/Observer.java`: **Observer pattern** interface (`onStockChanged()`),
  implemented by `ExpirationAlertService`.
- `strategy/`: **Strategy pattern**, the rules that depend on the date type.
  `UseByStrategy` rejects a past date and blocks dispatch after the expiration
  day; `BestBeforeStrategy` accepts past dates (with confirmation) and keeps the
  batch dispatchable.
- `factory/Factory.java`: **Factory pattern**. Selects the strategy for a date
  type, creates `BatchEntity` and `BatchDTO` objects and calculates the tier
  from `stockdate.alert.red-days` (7) and `stockdate.alert.yellow-days` (14).

### `persistence/`

- `entity/`: `BatchEntity` (UUID id, product, category, quantity, location,
  expiration date and type, active flag), `CategoryEntity`, `UserEntity`
  (username, full name, BCrypt hash, role, active flag), `StockMovementEntity`
  (batch, user, type, quantity, reason, timestamp), and the enums
  `MovementType` and `DiscardReason` (expired, damaged, spoiled, other).
- `converter/LocalDateStringConverter.java`: stores `LocalDate` values as ISO
  text (`YYYY-MM-DD`) in SQLite, so they sort correctly.
- `repository/`: Spring Data JPA interfaces. `InventoryRepository` (active-batch
  search by text, category and status, ordered by expiration date),
  `CategoryRepository`, `UserRepository` (lookup by username and count of
  active admins) and `MovementRepository` (history and movements of a month).

## Resources: `src/main/resources`

- `application.properties`: SQLite connection (one connection in the pool,
  because SQLite accepts a single writer), session timeout (45 minutes),
  bootstrap admin (`STOCKDATE_ADMIN_USERNAME` / `STOCKDATE_ADMIN_PASSWORD`),
  browser launch and the tier thresholds.
- `schema.sql`: creates the `category`, `users`, `batch` and `stock_movement`
  tables with their foreign keys and checks (for example, a discard or
  adjustment must have a reason, and a movement quantity cannot be negative).
  Hibernate schema generation is disabled (`ddl-auto=none`).
- `static/`: the frontend served by Spring Boot.

| Page | Purpose | Script |
|---|---|---|
| `index.html` | Login, with session-expired, logout and deactivated-account notices | `login.js` |
| `main.html` | Dashboard: counts per tier, expired-stock banner, urgent batches | `main.js` |
| `products.html` | Search and filter batches; add, edit or deactivate a batch; create categories | `app.js` |
| `dispatch.html` | FEFO dispatch with override reason | `inventory-operations.js` |
| `movements.html` | Stock movement history | `inventory-operations.js` |
| `admin/discards.html` | Admin discard form | `inventory-operations.js` |
| `admin/reports.html` | Monthly report with chart and CSV export | `admin.js` |
| `admin/users.html` | Account management | `admin.js` |

`js/common.js` is loaded by every signed-in page: CSRF handling, fetch helpers,
notices, date formatting, role-aware navigation and logout. `css/styles.css`
holds the shared layout and colors; the status badges and secondary text meet
WCAG AA contrast (the `--muted` color was darkened in Phase 3, BUG-02).

## Tests: `src/test/java/stockdate`

55 automated tests in 13 classes, run with `gradlew test` (or `gradlew check`,
which also runs JaCoCo, PMD and Checkstyle).

| Class | Level | What it checks |
|---|---|---|
| `InventoryManagerTest` | Unit | Registration, editing, date rules, FEFO dispatch and override, stock limits, discards, transaction notifications (17 tests) |
| `UserServiceTest` | Unit | Duplicate usernames, invalid roles, self-changes, last active admin, blank password keeps the hash (8 tests) |
| `FactoryTest` | Unit | Tier boundaries at -1, 0, 7, 8, 14 and 15 days, dispatchability, startup checks of the thresholds |
| `ExpirationAlertServiceTest` | Unit | Dashboard counts, pinned batches, cache and invalidation |
| `DashboardDateChangeTest` | Unit | The cached summary is rebuilt after midnight with no stock change |
| `ReportServiceTest` | Unit | Monthly totals, waste rate, invalid or missing month |
| `StatusBadgeContrastTest` | Unit | WCAG AA contrast of the badges and the `--muted` text, read from `styles.css` |
| `InventoryApiTest` | Integration | Login, batch registration with its ENTRY row, unknown category, empty search, dispatch of a missing batch (404), two simultaneous dispatches of the last units |
| `AdminRouteSecurityTest` | Integration | A volunteer gets 403 on the 9 admin APIs and pages |
| `DeactivatedAccountLoginTest` | Integration | Deactivated-account and generic login error redirects |
| `InventoryFilterAndCategoryTest` | Integration | Status and category filters, category creation |
| `DatabaseErrorHandlingTest` | Integration | A database error returns 503 on the dashboard and on dispatch |
| `LegacyDatabaseMigratorTest` | Integration | Migration of an old database, a current database left untouched, rollback on error |

- `NfrIntegrationTestSupport.java`: shared setup for the integration tests
  (MockMvc, in-memory SQLite, a test volunteer and a category).
- `BatchSavePerformanceTest.java`: tagged `performance`; runs only with
  `gradlew performanceTest` (NFR-PERF-02).

## Verification scripts and load test

- `scripts/verification_helpers.py`: shared helpers (free port, CSRF login,
  health check, build folder).
- `scripts/verify_portable_jar.py`: starts the built JAR with a temporary
  database and checks login, batch registration and its ENTRY movement
  (NFR-PORT-01).
- `scripts/verify_crash_atomicity.py`: kills the application between the batch
  INSERT and its movement and checks that nothing was half-saved (NFR-REL-02).
- `scripts/verify_availability.py`: probes `/actuator/health` every minute for
  eight hours by default and writes a CSV (NFR-REL-01).
- `scripts/seed_load_test_data.py`: fills `loadtest/loadtest.db` with 10,000
  batches; it refuses to write into `stockdate.db`.
- `loadtest/stockdate-search.jmx`: JMeter plan for NFR-PERF-01 (search, status
  filter and dashboard per virtual user).
- `loadtest/results-<N>-users.jtl` and `loadtest/report-<N>-users/`: raw
  results and HTML reports of the Phase 3 runs (5 to 500 users), kept as
  evidence for NFR-PERF-01. `loadtest/loadtest.db` is the seeded database.
- `availability-results.csv`: the 481 health checks of the 8-hour availability
  run (NFR-REL-01).

## Continuous integration

`.github/workflows/nfr-verification.yml` (at the repository root) runs on every
push to `main` and on every pull request, on Windows, macOS and Linux with
Java 17:

1. `gradlew build`: compiles, runs the 55 tests, checks the JaCoCo coverage
   rule and runs PMD and Checkstyle.
2. `verify_portable_jar.py` on the built JAR (NFR-PORT-01).
3. `verify_crash_atomicity.py` (NFR-REL-02).

The test, coverage and analysis reports of each system are uploaded as build
artifacts.

## Build tools and root files

- `build.gradle`: plugins, dependencies (Spring Web, Data JPA, Validation,
  Actuator, Security, SQLite JDBC and the Hibernate community dialects), Java
  17, the `performanceTest` task, the JaCoCo rule (at least 80% line coverage
  for `InventoryManager`, `ExpirationAlertService` and `ReportService`), PMD and
  Checkstyle. On Windows it writes the build output to
  `%LOCALAPPDATA%\Stockdate\Stockdate\build` to avoid synchronization problems
  in folders such as OneDrive; the `STOCKDATE_BUILD_DIR` environment variable
  overrides the location.
- `config/pmd/ruleset.xml`: the bestpractices, errorprone, multithreading and
  security categories, plus `CognitiveComplexity`, `NPathComplexity`,
  `AvoidCatchingGenericException` and `ExceptionAsFlowControl`, added after the
  Phase 3 static analysis.
- `config/checkstyle/checkstyle.xml`: code style rules (naming, imports,
  braces, line length).
- `gradlew` / `gradlew.bat` and `gradle/wrapper/`: the Gradle Wrapper.
- `start.sh`, `start.bat` and `run.bat`: start the application; `run.bat` finds
  an available JDK on Windows.
- `migrate-category.sql`: manual helper for an old category column; the startup
  migration already does this automatically.
- `settings.gradle`, `.gitignore` and `.gitattributes`: project name, ignored
  files and line endings.
- `Information/`: Phase 1, Phase 2 and Phase 3 documents, the program guide and
  reference material. Not read by the application.
- `stockdate.db`: the SQLite inventory data. Keep it when backing up or moving
  the application.

## Local and generated folders

- `.gradle/`: local Gradle caches; Gradle regenerates them.
- `.idea/` and `*.iml`: IntelliJ IDEA settings.
- `build/`: compiled classes, the JAR and the test, coverage and analysis
  reports. It can always be regenerated.

To share the source code, include `src/`, `config/`, `scripts/`, `loadtest/`,
`gradle/wrapper/`, the Gradle files and the launchers. JDK 17 or later is
required, and Gradle needs internet access on the first run to download
dependencies.

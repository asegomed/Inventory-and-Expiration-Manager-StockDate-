# StockDate: Inventory and Expiration Manager

[![Build and NFR verification](https://github.com/asegomed/Inventory-and-Expiration-Manager-StockDate-/actions/workflows/nfr-verification.yml/badge.svg)](https://github.com/asegomed/Inventory-and-Expiration-Manager-StockDate-/actions/workflows/nfr-verification.yml)

**StockDate** is a web application designed to solve a critical problem: the inefficient management of inventory and expiration dates in small businesses and local food banks. Its main objective is to drastically reduce food waste and optimize the time of volunteers and coordinators.

---

## Team Members
* **Hugo Cobo Diaz Guerra**
* **Ángel Luis Segovia Medina**
* **Francisco Ingelmo**
* **Enrique Barrera Ruperez**

---

## What are we developing? (Project Scope)
* **Batch management:** Registration, search and editing of food batches with their expiration date and date type (use-by or best-before).
* **Control Panel (Dashboard):** Automatic visual alerts (Expired, Red, Yellow, Green) to identify products nearing their expiration date at a glance.
* **FEFO dispatch and discards:** Stock exits that follow First-Expired, First-Out, and write-offs of spoiled food with a reason.
* **Waste Reports:** Monthly reports with the waste rate to optimize purchasing or donation decisions.
* **Role-Based Access Control:** Two roles: **ADMIN** (coordinator) and **VOLUNTEER** (field staff).

---

## Project Status

| Phase | Weeks | Status |
|---|---|---|
| Phase 1: Planning and Analysis | 1-5 | Done ([`Stockdate/Information/`](Stockdate/Information/)) |
| Phase 2: Implementation Details | 6-11 | Done ([`Stockdate`](Stockdate)) |
| Phase 3: Quality, Testing and Validation | 12-14 | Done ([`StockDate_Phase3_Weeks_12_14_.pdf`](Stockdate/Information/StockDate_Phase3_Weeks_12_14_.pdf)) |

Phase 2 (implementation):
* **Project structure (week 7):** Layered architecture (presentation, service, persistence) with Gradle, Spring Data JPA, Spring Security, Actuator, JaCoCo, Checkstyle and PMD.
* **Design patterns (week 9):** Observer, Strategy and Factory (see [`Stockdate/README.md`](Stockdate/README.md#design-patterns)).
* **Database schema (week 11):** Normalized tables for users, categories, batches and stock movements.
* **Use cases UC-01 to UC-08:** login with roles, batch registration and search, FEFO dispatch, dashboard alerts, admin discards, monthly waste reports with CSV export, and user management.

Phase 3 (quality, testing and validation):
* **Test suite:** 55 automated tests in 13 classes (unit and integration), all passing. Instruction coverage rose from 72% to 90%; the core services have 99-100% line coverage.
* **Test cases:** 25 documented test cases (TC-01 to TC-25): 22 automated and 3 checked manually in the browser.
* **Non-functional requirements:** 9 of 11 fully verified, including a JMeter load test with 10,000 batches (search p95 = 23 ms, limit 200 ms) and an 8-hour availability run (100% UP). NFR-PORT-01 was verified only on Windows, and NFR-USA-01 (sessions with users) is pending.
* **Defects:** two found and fixed with a regression test each: database errors returned HTTP 500 instead of 503 (BUG-01), and low-contrast secondary text (BUG-02).
* **Static analysis:** PMD design rules enabled; 5 problems fixed (startup migration, FEFO dispatch, user updates and generic catch blocks), and the stricter rules were added to the build.
* **Next iteration:** Playwright browser tests, timed sessions with non-technical users, and splitting `InventoryManager`.

---

## Run

From `Stockdate/` run `start.bat` on Windows or `./start.sh` on macOS/Linux.
The application is served at `http://localhost:8080`. See
[`Stockdate/README.md`](Stockdate/README.md) for detailed operating
instructions, API endpoints, and project structure. The explanation of the
Java layers and folders is in
[`Stockdate/docs/explicacion.md`](Stockdate/docs/explicacion.md).

---

## Technical Stack & Current Setup
* **Backend:** Java 17 with the **Spring Boot** framework.
* **Frontend:** HTML, CSS, and JavaScript (REST API + client-side rendering).
* **Database:** SQLite, accessed through Spring Data JPA.
* **Build tool:** Gradle (Wrapper included).
* **Quality:** JUnit 5, Mockito, Spring Boot Test (MockMvc), JaCoCo, Checkstyle, PMD, Apache JMeter (load test) and Lighthouse (accessibility).
* **Development Environment (IDE):** IntelliJ IDEA.
* **Deployment:** Executable JAR with `start.bat` / `start.sh`. Docker is optional (ADR-03).
* **Version Control & Management:** Git and GitHub Projects.
* **Continuous integration:** GitHub Actions builds and verifies every push to `main` and every pull request on Windows, macOS and Linux ([`nfr-verification.yml`](.github/workflows/nfr-verification.yml)).

---

## Repository Structure
* [`Stockdate/`](Stockdate/): Application source code. See its [`README.md`](Stockdate/README.md) to run, build and test it.
* [`Esquemas_Phase1/`](Esquemas_Phase1/): PlantUML diagrams from Phase 1 (class, component and sequence diagrams).
* [`Stockdate/Information/`](Stockdate/Information/): Phase 1, Phase 2 and Phase 3 documents.
* [`.github/workflows/`](.github/workflows/): CI workflow (build, tests, static analysis and NFR checks).

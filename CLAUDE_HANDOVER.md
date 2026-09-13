# Session Handover Summary

This document serves as a comprehensive log of all architectural, structural, and CI/CD changes made during the recent session to transition the `Oakebase` project into a monorepo format. This ensures seamless continuity for future AI agents or developers.

## 1. Monorepo Structural Changes
The project was restructured from a root-level Spring Boot application into a standard monorepo setup:
*   **`core/` folder created:** All backend Java code, `pom.xml`, Maven wrappers (`mvnw`, `.mvn`, `mvnw.cmd`), and the `target/` directory were moved securely into this folder.
*   **`web/` folder created:** An empty placeholder folder was prepared for future frontend development.
*   **Root files preserved:** The `Makefile`, `.env` files, `docker-compose.yml`, and `docker/` configuration remain at the root to serve as global orchestrators for the entire monorepo stack.
*   **Makefile Updated:** The root `Makefile` was updated so that Maven commands seamlessly target the core directory (`MVN := ./core/mvnw -f core/pom.xml`). Running `make test`, `make build`, or `make run` from the root functions identically to how it did before.

## 2. Documentation Restructuring (`docs/core/`)
To properly support the monorepo, the documentation structure was updated:
*   **`docs/core/` Created:** All existing documentation (`PROGRESS.md`, `DEFINITION_OF_DONE.md`, `BACKLOG.md`, `api/`, `plans/`, etc.) was moved into `docs/core/` to leave room for a future `docs/web/` directory.
*   **Global Path Updates:** All path references across the repository were updated to reflect the new structure. Specifically, references to `docs/` became `docs/core/`, `src/` became `core/src/`, and `pom.xml` became `core/pom.xml`. This was applied extensively to:
    *   `AGENTS.md` and `CLAUDE.md` at the root.
    *   All markdown files inside `docs/core/`.
    *   All agent definition files inside both `.claude/agents/` and `.codex/agents/` (e.g., `concurrency-stress-tester` and `definition-of-done-auditor`).

## 3. "Docs as Code" Test Fixes
The Oakebase architecture uses "Living Documentation" tests (`ErrorCatalogTest.java` and `PermissionCatalogTest.java`) that generate API markdown files based on the Java code.
*   Because the tests now execute with `core/` as their working directory, their file-writing paths were updated from `docs/api/...` to `../docs/core/api/...`. 
*   This was successfully verified; `make test` runs completely green (317 passing tests) and successfully generates the markdown at the root `docs/core/api/` location.

## 4. CI/CD & GitHub Actions Updates
The GitHub Actions pipeline was strictly customized for the monorepo setup:
*   **Path Filtering (`.github/workflows/core.yml`):**
    *   The `build.yml` file was renamed to `core.yml` and the workflow name was changed to `core-build`.
    *   Path triggers were added (`paths: ['core/**', '.github/workflows/core.yml']`) so that any future commits made exclusively to the `web/` directory will **not** trigger the backend test/build pipeline.
    *   Maven test-report upload paths were fixed to point to `core/target/`.
*   **Automated Docker Publish (GHCR):**
    *   A new `publish` job was appended to `core.yml`.
    *   It securely leverages the built-in `GITHUB_TOKEN` to build and push the Docker image to the GitHub Container Registry (`ghcr.io/agnoslimited/oakebase-core`).
    *   It tags images automatically with `latest` and the specific commit SHA.

## 5. Production Dockerfile (`core/Dockerfile`)
A production-grade, highly secure, multi-stage Dockerfile was created for the backend:
*   **Stage 1 (Builder):** Uses `eclipse-temurin:25-jdk`. It deliberately copies the `pom.xml` and `.mvn` folder first to download dependencies, leveraging Docker layer caching to speed up future builds.
*   **Test Skipping (`-Dmaven.test.skip=true`):** The builder explicitly skips tests during the Docker build stage. *Reasoning:* The Docker build context only copies the `core/` folder, meaning the root `docs/core/` folder is inaccessible, which causes the Living Documentation tests to fail inside the container. Since the GitHub Action pipeline already thoroughly executes `make test` on the full repo before the Docker build begins, skipping tests inside the container is both safe and necessary.
*   **Stage 2 (Runtime):** Uses the lightweight `eclipse-temurin:25-jre`. It establishes a secure, non-root `spring` user/group and forces the `TZ=UTC` environment variable to ensure timezone consistency per the strict Oakebase specifications.

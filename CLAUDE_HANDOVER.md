# Session Handover Summary

Doc log all arch/structure/CI changes from session — moved `Oakebase` project to monorepo format. Ensure smooth handoff future AI agents/devs.

## 1. Monorepo Structural Changes
Restructured from root-level Spring Boot app to standard monorepo:
*   **`core/` folder created:** All backend Java code, `pom.xml`, Maven wrappers (`mvnw`, `.mvn`, `mvnw.cmd`), `target/` dir moved into folder.
*   **`web/` folder created:** Empty placeholder for future frontend work.
*   **Root files preserved:** `Makefile`, `.env` files, `docker-compose.yml`, `docker/` config stay at root — global orchestrators for whole monorepo stack.
*   **Makefile Updated:** Root `Makefile` updated so Maven commands target core dir (`MVN := ./core/mvnw -f core/pom.xml`). `make test`, `make build`, `make run` from root work same as before.

## 2. Documentation Restructuring (`docs/core/`)
To support monorepo, doc structure updated:
*   **`docs/core/` Created:** All existing docs (`PROGRESS.md`, `DEFINITION_OF_DONE.md`, `BACKLOG.md`, `api/`, `plans/`, etc.) moved into `docs/core/`, leaves room for future `docs/web/`.
*   **Global Path Updates:** All path refs repo-wide updated for new structure. `docs/` → `docs/core/`, `src/` → `core/src/`, `pom.xml` → `core/pom.xml`. Applied to:
    *   `AGENTS.md` and `CLAUDE.md` at root.
    *   All markdown files in `docs/core/`.
    *   All agent def files in `.claude/agents/` and `.codex/agents/` (e.g. `concurrency-stress-tester`, `definition-of-done-auditor`).

## 3. "Docs as Code" Test Fixes
Oakebase arch uses "Living Documentation" tests (`ErrorCatalogTest.java`, `PermissionCatalogTest.java`) — gen API markdown from Java code.
*   Since tests now run with `core/` as working dir, file-write paths updated `docs/api/...` → `../docs/core/api/...`.
*   Verified: `make test` fully green (317 passing tests), generates markdown at root `docs/core/api/` correctly.

## 4. CI/CD & GitHub Actions Updates
GitHub Actions pipeline customized for monorepo:
*   **Path Filtering (`.github/workflows/core.yml`):**
    *   `build.yml` renamed `core.yml`, workflow name changed `core-build`.
    *   Path triggers added (`paths: ['core/**', '.github/workflows/core.yml']`) — future commits touching only `web/` won't trigger backend test/build pipeline.
    *   Maven test-report upload paths fixed to point `core/target/`.
*   **Automated Docker Publish (GHCR):**
    *   New `publish` job appended to `core.yml`.
    *   Uses built-in `GITHUB_TOKEN` to build/push Docker image to GitHub Container Registry (`ghcr.io/agnoslimited/oakebase-core`).
    *   Auto-tags images `latest` + commit SHA.

## 5. Production Dockerfile (`core/Dockerfile`)
Built production-grade, secure, multi-stage Dockerfile for backend:
*   **Stage 1 (Builder):** Uses `eclipse-temurin:25-jdk`. Copies `pom.xml` + `.mvn` folder first for dep download, leverages Docker layer caching, speeds future builds.
*   **Test Skipping (`-Dmaven.test.skip=true`):** Builder skips tests during Docker build. *Why:* Docker build context only copies `core/` folder — root `docs/core/` inaccessible, breaks Living Documentation tests inside container. GitHub Action pipeline already runs `make test` on full repo before Docker build starts, so skipping tests in container safe + necessary.
*   **Stage 2 (Runtime):** Uses lightweight `eclipse-temurin:25-jre`. Sets up secure non-root `spring` user/group, forces `TZ=UTC` env var for timezone consistency per strict Oakebase spec.
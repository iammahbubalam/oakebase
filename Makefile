# Oakebase — development commands.
#
# `make` on its own lists everything. Targets are grouped: environment, application, database,
# tests, quality.

.DEFAULT_GOAL := help
.PHONY: sync-env release deploy-psql import-test deploy-backup deploy-restore-check help web-e2e web-gates credentials env-init dev prod stop stop-dev stop-prod restart-dev restart-prod status logs-dev-be logs-dev-fe \
        logs-prod-be logs-prod-fe be-dev be-prod fe-dev fe-prod db-create db-create-dev db-create-prod db-backup \
        db-restore db-drop psql-dev psql-prod rebuild up-db web-check demo up down restart logs ps fresh wait-db run build clean jwt-keygen \
        psql db-reset migrate migrate-info seed \
        test it verify boundary check pgadmin env doctor

MVN     := ./core/mvnw -f core/pom.xml
COMPOSE := docker compose

# Deliberately '=' and not ':=' — a simply-expanded variable would be evaluated here, before
# DB_USER and DB_NAME are assigned below, and would silently produce 'psql -U  -d '.
PSQL     = $(COMPOSE) exec -T postgres psql -U $(DB_USER) -d $(DB_NAME)

# User, port and password come from .env (the Postgres container); the database name from env/backend.dev.env,
# the one place it is written. Defaults match docker-compose.
DB_USER := $(shell grep -E '^POSTGRES_USER=' .env 2>/dev/null | cut -d= -f2)
DB_NAME := $(shell grep -E '^POSTGRES_DB=' env/backend.dev.env 2>/dev/null | cut -d= -f2)
DB_PORT := $(shell grep -E '^POSTGRES_PORT=' .env 2>/dev/null | cut -d= -f2)
DB_PASS := $(shell grep -E '^POSTGRES_PASSWORD=' .env 2>/dev/null | cut -d= -f2)
PG_PORT := $(shell grep -E '^PGADMIN_PORT=' .env 2>/dev/null | cut -d= -f2)
DB_USER := $(if $(DB_USER),$(DB_USER),oakebase)
DB_NAME := $(if $(DB_NAME),$(DB_NAME),oakebase_dev)
DB_PORT := $(if $(DB_PORT),$(DB_PORT),5432)
DB_PASS := $(if $(DB_PASS),$(DB_PASS),oakebase)
PG_PORT := $(if $(PG_PORT),$(PG_PORT),5050)

help: ## List available commands
	@echo "Oakebase"
	@echo ""
	@grep -hE '^[a-z-]+:.*?## .*$$' $(MAKEFILE_LIST) \
		| awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-14s\033[0m %s\n", $$1, $$2}'
	@echo ""
	@echo "  first run:  make env-init && make dev      (dev stack: postgres + backend + web)"
	@echo "              make env-init && make prod     (production-profile stack, its own database)"

# ---------------------------------------------------------------- environment

env: ## Create .env from .env.example if it does not exist
	@test -f .env && echo ".env already exists, leaving it alone" \
		|| (cp .env.example .env && echo "created .env from .env.example")

up: ## Start postgres and pgadmin
	$(COMPOSE) up -d
	@$(MAKE) --no-print-directory wait-db
	@echo ""
	@echo "  postgres  localhost:$(DB_PORT)   db=$(DB_NAME) user=$(DB_USER)"
	@echo "  pgadmin   http://localhost:$(PG_PORT)"

down: ## Stop containers, keep the data
	$(COMPOSE) down

restart: down up ## Restart containers

ps: ## Show container status
	$(COMPOSE) ps

logs: ## Tail container logs
	$(COMPOSE) logs -f --tail=100

wait-db: ## Block until postgres accepts connections
	@printf "waiting for postgres"
	@until $(COMPOSE) exec -T postgres pg_isready -U $(DB_USER) -d $(DB_NAME) >/dev/null 2>&1; do \
		printf "."; sleep 1; \
	done; echo " ready"

fresh: ## DESTROY the database volume, recreate it, re-run every migration
	@echo "This deletes all local data in the oakebase_postgres_data volume."
	@printf "type 'yes' to continue: " && read ans && [ "$$ans" = "yes" ]
	$(COMPOSE) down -v
	$(COMPOSE) up -d
	@$(MAKE) --no-print-directory wait-db
	@$(MAKE) --no-print-directory migrate
	@echo "database rebuilt from migrations"

pgadmin: ## Open pgadmin in a browser
	@xdg-open http://localhost:$(PG_PORT) 2>/dev/null \
		|| open http://localhost:$(PG_PORT) 2>/dev/null \
		|| echo "open http://localhost:$(PG_PORT)"

# ---------------------------------------------------------------- application

jwt-keygen: ## Generate an RSA-2048 signing key pair for JWT_PRIVATE_KEY
	@command -v openssl >/dev/null || { echo "openssl not found"; exit 1; }
	@echo "# Paste the line below into env/backend.dev.env (or .prod.env) — it is a private key, never commit it."
	@echo ""
	@openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null \
		| awk '{ printf "%s\\n", $$0 }' \
		| sed 's/^/JWT_PRIVATE_KEY=/'
	@echo ""
	@echo ""
	@echo "The public half is derived from this at startup and served at"
	@echo "  GET /.well-known/jwks.json"
	@echo "so there is nothing else to generate or store."

run: ## Run the application with the dev profile (settings from env/backend.dev.env)
	@set -a; . ./env/backend.dev.env; set +a; \
	$(MVN) spring-boot:run -Dspring-boot.run.profiles=dev

demo: ## Load the demo company through the running API (needs `make run` in another terminal; reads the bootstrap admin from env/backend.dev.env unless DEMO_ADMIN_* is set)
	@# The same file `make run` starts the backend with, so the admin is the one that exists. Overridable:
	@#   DEMO_ADMIN_USERNAME=... DEMO_ADMIN_PASSWORD=... make demo
	@set -a; [ -f ./env/backend.dev.env ] && . ./env/backend.dev.env; set +a; \
	DEMO_ADMIN_USERNAME="$${DEMO_ADMIN_USERNAME:-$$BOOTSTRAP_ADMIN_USERNAME}" \
	DEMO_ADMIN_PASSWORD="$${DEMO_ADMIN_PASSWORD:-$$BOOTSTRAP_ADMIN_PASSWORD}" \
	python3 scripts/demo/load_demo.py

build: ## Compile and package, skipping tests
	$(MVN) -q package -DskipTests

clean: ## Remove build output
	$(MVN) -q clean

# ---------------------------------------------------------------- database

psql: ## Open a psql shell
	$(COMPOSE) exec postgres psql -U $(DB_USER) -d $(DB_NAME)

migrate: ## Apply pending migrations without booting the app
	@# Not -q: the whole point is seeing which migrations ran, or that none did.
	$(MVN) flyway:migrate -ntp \
		-Ddb.url=jdbc:postgresql://localhost:$(DB_PORT)/$(DB_NAME) \
		-Ddb.user=$(DB_USER) -Ddb.password=$(DB_PASS)

migrate-info: ## Show which migrations have run
	@$(PSQL) -c "SELECT installed_rank, version, description, success, installed_on \
		FROM flyway_schema_history ORDER BY installed_rank;"

db-reset: fresh ## Alias for fresh

schema: ## Print the tables in every module schema
	@$(PSQL) -c "SELECT table_schema, table_name FROM information_schema.tables \
		WHERE table_schema IN ('platform','identity','organization','catalog','supplier','customer', \
		'inventory','accounting','purchasing','sales') ORDER BY 1, 2;"

# ---------------------------------------------------------------- tests

test: ## Unit and architecture tests only — fast, no Docker needed
	$(MVN) test

it: ## Integration tests only — needs Docker
	$(MVN) verify -DskipUnitTests=true

verify: ## Everything: unit, architecture and integration tests
	$(MVN) verify

load: ## Throughput/latency baseline of the real endpoints (own app + own throw-away PostgreSQL container; ~3 min); writes core/target/load-baseline.md
	$(MVN) verify -Dtest=NoSuch -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=LoadBaseline -Dfailsafe.failIfNoSpecifiedTests=false
	@cat core/target/load-baseline.md

boundary: ## Just the module boundary rules
	$(MVN) -q test -Dtest=ModuleBoundaryTest

check: verify ## What CI runs

doctor: ## Check that the local toolchain is usable
	@echo "java    $$(java -version 2>&1 | head -1)"
	@echo "maven   $$($(MVN) -v 2>/dev/null | head -1)"
	@echo "docker  $$(docker --version 2>/dev/null || echo 'NOT FOUND')"
	@echo "compose $$($(COMPOSE) version --short 2>/dev/null || echo 'NOT FOUND')"
	@test -f .env && echo ".env    present" || echo ".env    MISSING — run 'make env'"
	@$(COMPOSE) ps --status running --format '{{.Service}}' 2>/dev/null \
		| sed 's/^/running /' || true

# ---------------------------------------------------------------- environments (dev / prod)
#
# Two complete, independent stacks, each with its own env files, database, ports and logs:
#
#              backend   web     database         env files
#   dev        :8080     :3001   oakebase_dev env/backend.dev.env  env/web.dev.env
#   prod       :8081     :3002   oakebase_prod    env/backend.prod.env env/web.prod.env
#
# The env files are real, not templates — edit them, then `make restart-dev` / `make restart-prod`.
# Process ids, logs and the jar each stack runs live in .run/ (git-ignored).

STACK := ./scripts/stack.sh
ENV  ?= dev

env-init: ## Create env/*.env (real files, generated keys and passwords) if they do not exist
	@$(STACK) init

up-db: ## Start postgres only (docker), waits until it is healthy
	@$(COMPOSE) up -d --wait postgres

dev: up-db db-create-dev ## DEV: postgres + database + backend + web, all in the background
	@$(STACK) start dev
	@echo ""; $(STACK) status

prod: up-db db-create-prod ## PROD: postgres + database + backend (prod profile) + web (production build)
	@$(STACK) start prod
	@echo ""; $(STACK) status

stop: stop-dev stop-prod ## Stop both stacks (postgres keeps running; `make down` stops it)

stop-dev: ## Stop the dev backend and web
	@$(STACK) stop dev

stop-prod: ## Stop the prod backend and web
	@$(STACK) stop prod

restart-dev: ## Restart the dev stack (picks up env/*.dev.env and a rebuilt jar)
	@$(STACK) stop dev
	@$(STACK) start dev

restart-prod: ## Restart the prod stack (rebuilds the web app)
	@$(STACK) stop prod
	@$(STACK) start prod

be-dev: ## Start only the dev backend
	@$(STACK) start dev be

be-prod: ## Start only the prod backend
	@$(STACK) start prod be

fe-dev: ## Start only the dev web app (next dev, hot reload)
	@$(STACK) start dev fe

fe-prod: ## Build and start only the prod web app
	@$(STACK) start prod fe

rebuild: ## Rebuild the backend jar (then `make restart-dev` / `restart-prod`)
	$(MVN) -q package -DskipTests

status: ## What is running: both stacks, ports and databases
	@$(STACK) status

logs-dev-be: ## Follow the dev backend log
	@$(STACK) logs dev be

logs-dev-fe: ## Follow the dev web log
	@$(STACK) logs dev fe

logs-prod-be: ## Follow the prod backend log
	@$(STACK) logs prod be

logs-prod-fe: ## Follow the prod web log
	@$(STACK) logs prod fe

db-create-dev: ## Create the dev database if missing
	@$(STACK) db-create dev

db-create-prod: ## Create the prod database and role if missing
	@$(STACK) db-create prod

db-create: ## Create a database: make db-create ENV=dev|prod
	@$(STACK) db-create $(ENV)

psql-dev: ## psql shell on the dev database
	@$(STACK) psql dev

psql-prod: ## psql shell on the prod database
	@$(STACK) psql prod

import-test: ## Unit tests of the go-live importer (no backend needed)
	@python3 -I -m unittest discover -s scripts/import/tests

DEPLOY_HOST ?= prod
DEPLOY_PATH ?= oakebase

sync-env: ## Copy the PRODUCTION env files (env/{backend,web,postgres,tunnel}.prod.env - never the dev ones) to the server: DEPLOY_HOST=prod DEPLOY_PATH=oakebase
	@for f in backend web postgres tunnel; do [ -f env/$$f.prod.env ] || { echo "env/$$f.prod.env is missing"; exit 1; }; done
	@ssh $(DEPLOY_HOST) 'mkdir -p $(DEPLOY_PATH)/env && chmod 700 $(DEPLOY_PATH)/env'
	@rsync -v --chmod=F600 env/backend.prod.env env/web.prod.env env/postgres.prod.env env/tunnel.prod.env $(DEPLOY_HOST):$(DEPLOY_PATH)/env/
	@echo "synced to $(DEPLOY_HOST):$(DEPLOY_PATH)/env/  (the dev env files and credentials.txt are never copied; nothing on the server is deleted)"
	@echo "a changed value takes effect at the next release: push, or  ssh $(DEPLOY_HOST) 'cd $(DEPLOY_PATH) && make release'"

release: ## On the SERVER: verify, pull, prove and release the images of a commit by hand: make release COMMIT=<full sha> (the workflow does the same on a push)
	@deploy/deploy.sh $(COMMIT)

deploy-psql: ## On the SERVER: a psql shell in the production database (deploy/psql.sh; 'root' as an argument for the database root)
	@deploy/psql.sh $(ARGS)

deploy-backup: ## Production database dump (deploy/backup.sh)
	@deploy/backup.sh

deploy-restore-check: ## Prove the newest production dump restores and the books balance
	@deploy/restore-check.sh

db-backup: ## Dump a database to backups/: make db-backup ENV=dev|prod
	@$(STACK) db-backup $(ENV)

db-restore: ## Restore a dump into a database: make db-restore ENV=dev FILE=backups/x.sql.gz
	@$(STACK) db-restore $(ENV) $(FILE)

db-drop: ## DELETE a database (asks you to type its name): make db-drop ENV=dev|prod
	@$(STACK) db-drop $(ENV)

web-check: ## Web quality gates: lint, types, unit tests, format, API contract
	cd web && pnpm check

credentials: ## Print the web logins and database passwords of both stacks (read from env/*.env)
	@for e in dev prod; do \
		. ./env/backend.$$e.env; . ./env/web.$$e.env; \
		echo "$$e  web http://localhost:$$WEB_PORT   login $$BOOTSTRAP_ADMIN_USERNAME / $$BOOTSTRAP_ADMIN_PASSWORD"; \
		echo "$$e  api http://localhost:$$SERVER_PORT   db $$POSTGRES_DB   user $${DB_USERNAME:-$$POSTGRES_USER} / $${DB_PASSWORD:-$$POSTGRES_PASSWORD}"; \
	done

web-e2e: ## Web end-to-end tests against the real backend on the dev database (ARGS="e2e/sales-flow.spec.ts" for one file)
	@./scripts/e2e.sh $(ARGS)

web-gates: ## Every web gate: check, build, budget, audit, end-to-end
	@./scripts/web-gates.sh

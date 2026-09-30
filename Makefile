# Oakebase — development commands.
#
# `make` on its own lists everything. Targets are grouped: environment, application, database,
# tests, quality.

.DEFAULT_GOAL := help
.PHONY: help demo up down restart logs ps fresh wait-db run build clean jwt-keygen \
        psql db-reset migrate migrate-info seed \
        test it verify boundary check pgadmin env doctor

MVN     := ./core/mvnw -f core/pom.xml
COMPOSE := docker compose

# Deliberately '=' and not ':=' — a simply-expanded variable would be evaluated here, before
# DB_USER and DB_NAME are assigned below, and would silently produce 'psql -U  -d '.
PSQL     = $(COMPOSE) exec -T postgres psql -U $(DB_USER) -d $(DB_NAME)

# Read from .env when present, otherwise the same defaults docker-compose uses.
DB_USER := $(shell grep -E '^POSTGRES_USER=' .env 2>/dev/null | cut -d= -f2)
DB_NAME := $(shell grep -E '^POSTGRES_DB=' .env 2>/dev/null | cut -d= -f2)
DB_PORT := $(shell grep -E '^POSTGRES_PORT=' .env 2>/dev/null | cut -d= -f2)
DB_PASS := $(shell grep -E '^POSTGRES_PASSWORD=' .env 2>/dev/null | cut -d= -f2)
PG_PORT := $(shell grep -E '^PGADMIN_PORT=' .env 2>/dev/null | cut -d= -f2)
DB_USER := $(if $(DB_USER),$(DB_USER),oakebase)
DB_NAME := $(if $(DB_NAME),$(DB_NAME),oakebase)
DB_PORT := $(if $(DB_PORT),$(DB_PORT),5432)
DB_PASS := $(if $(DB_PASS),$(DB_PASS),oakebase)
PG_PORT := $(if $(PG_PORT),$(PG_PORT),5050)

help: ## List available commands
	@echo "Oakebase"
	@echo ""
	@grep -hE '^[a-z-]+:.*?## .*$$' $(MAKEFILE_LIST) \
		| awk 'BEGIN {FS = ":.*?## "}; {printf "  \033[36m%-14s\033[0m %s\n", $$1, $$2}'
	@echo ""
	@echo "  first run:  make env && make up && make run"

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
	@echo "# Paste the line below into .env — it is a private key, never commit it."
	@echo ""
	@openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>/dev/null \
		| awk '{ printf "%s\\n", $$0 }' \
		| sed 's/^/JWT_PRIVATE_KEY=/'
	@echo ""
	@echo ""
	@echo "The public half is derived from this at startup and served at"
	@echo "  GET /.well-known/jwks.json"
	@echo "so there is nothing else to generate or store."

run: ## Run the application with the dev profile
	@JWT_PRIVATE_KEY="$$(grep -E '^JWT_PRIVATE_KEY=' .env 2>/dev/null | cut -d= -f2-)" \
	BOOTSTRAP_ADMIN_USERNAME="$${BOOTSTRAP_ADMIN_USERNAME:-$$(grep -E '^BOOTSTRAP_ADMIN_USERNAME=' .env 2>/dev/null | cut -d= -f2-)}" \
	BOOTSTRAP_ADMIN_PASSWORD="$${BOOTSTRAP_ADMIN_PASSWORD:-$$(grep -E '^BOOTSTRAP_ADMIN_PASSWORD=' .env 2>/dev/null | cut -d= -f2-)}" \
	$(MVN) spring-boot:run -Dspring-boot.run.profiles=dev

demo: ## Load the demo company through the running API (needs `make run`; DEMO_ADMIN_PASSWORD=...)
	@python3 scripts/demo/load_demo.py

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

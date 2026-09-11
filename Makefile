# Appreciation Vault — the only entry point you need to memorise.
#
# JAVA_HOME is exported here rather than in ~/.gradle/gradle.properties so that
# this repo does not force a JDK on numera, noos or compass. Every Homebrew JDK
# is keg-only, so `java` does not resolve on PATH; without this, Gradle
# self-selects JDK 26, which AGP does not support.

export JAVA_HOME := /opt/homebrew/opt/openjdk@21
GRADLE := ./gradlew

.DEFAULT_GOAL := help
.PHONY: help setup doctor db-up db-down db-reset db-new types contract tokens \
        web worker android test web-test check clean db-test

help: ## show this help
	@grep -hE '^[a-zA-Z_-]+:.*?## ' $(MAKEFILE_LIST) \
	  | awk 'BEGIN{FS=":.*?## "}{printf "  \033[36m%-12s\033[0m %s\n", $$1, $$2}'

doctor: ## check the toolchain is usable
	@echo "JAVA_HOME  $(JAVA_HOME)"
	@"$(JAVA_HOME)/bin/java" -version 2>&1 | head -1
	@node --version | sed 's/^/node       /'
	@command -v supabase >/dev/null && supabase --version | sed 's/^/supabase   /' \
	  || echo "supabase   ABSENT — brew install supabase/tap/supabase"
	@command -v colima >/dev/null && colima status 2>&1 | tail -1 | sed 's/^/colima     /' || true
	@df -h /Users | tail -1 | awk '{print "disk free  " $$4 " (" $$5 " used)"}'

setup: ## one-time: JS deps
	cd web && npm ci
	cd worker && npm ci

db-up: ## start colima + local supabase
	colima status >/dev/null 2>&1 || colima start
	supabase start

db-down: ## stop local supabase
	supabase stop

db-reset: ## re-apply all migrations + seed from scratch
	supabase db reset

db-new: ## create a migration:  make db-new name=add_thing
	supabase migration new $(name)

types: ## regenerate Postgres -> TypeScript into web/ and worker/
	tools/gen-types.sh

contract: ## dump wire-contract fixtures for the shared-module tests
	tools/gen-contract.sh

tokens: ## regenerate design tokens -> Kotlin + CSS
	$(GRADLE) generateTokens

test: ## shared-module tests (pure JVM, no emulator)
	$(GRADLE) :shared:allTests

web-test: ## web unit tests: node's own runner over web/src/**/*.test.mts (no runner dependency)
	node --import ./tools/web-test-loader.mjs --test 'web/src/**/*.test.mts'

web: ## dev-serve the contributor flow
	cd web && npm run dev

worker: ## dev-serve the scheduled-jobs worker
	cd worker && npx wrangler dev

android: ## install and launch the debug app
	$(GRADLE) :androidApp:installDebug

check: ## the pre-push gate
	$(GRADLE) checkTokens check
	@tools/gen-types.sh && git diff --exit-code -- web/src/lib/db worker/src/db \
	  || (echo "generated types are stale — commit them" && exit 1)
	cd web && npm run check
	$(MAKE) web-test
	cd worker && npx tsc --noEmit

clean:
	$(GRADLE) clean

db-test: ## reset, then run the SQL verification suite; exits non-zero on any ERROR, missing PASS or SKIPPED
	@# Files starting with _ are helpers, not tests. _shim.sql in particular stands in
	@# for Supabase's auth schema on a bare cluster and FAILS against the real stack,
	@# which owns schema auth. tools/db-test.sh skips them, and — unlike the grep
	@# this used to be — actually fails: psql runs with ON_ERROR_STOP, every TEST
	@# label declared in a file must report PASS, and a SKIPPED test is a failure.
	@tools/db-test.sh

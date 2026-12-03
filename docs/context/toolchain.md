---
title: Toolchain
type: context
status: draft
updated: 2026-12-02
sources:
  - pom.xml
  - README.md
  - bootstrap/check.sh
  - .github/workflows/knowledge-base.yml
  - ui/package.json
  - ui/angular.json
tags: [toolchain, commands]
---

# Toolchain — mb2e

The exact command for every routine task. Run each command in the repository
root, because `pom.xml` and `application_local_paths.yaml` are there.

| Task | Command | Notes |
|---|---|---|
| Build | `mvn -q clean verify` | Runs the tests and writes `target/mb2e.jar` (`README.md:81-82`, `pom.xml:50`) |
| Run locally, no write | `java -jar target/mb2e.jar run --dry-run` | Plans build and publish and writes nothing (`README.md:173`) |
| Run locally | `java -jar target/mb2e.jar run` | **Writes into the Pages repository.** |
| Video candidates | `java -jar target/mb2e.jar video --dry-run` | Reads the vault only; lists the notes that qualify for a video (`docs/knowledge/video-mode.md`) |
| Unit tests | `mvn test` | |
| Test coverage | `mvn -q clean verify` | JaCoCo writes `target/site/jacoco/index.html`; the build fails below 90 % of lines or 75 % of branches (`pom.xml`, plugin `jacoco-maven-plugin`) |
| Integration / end-to-end tests | `mvn test` | No separate phase in `pom.xml`. `CliEndToEndTest` starts the CLI as a separate Java process on a temporary vault and git target; `ServerModeEndToEndTest` and `DashboardLoginEndToEndTest` start the real server. The server tests and `PostgresDeploymentHistoryTest` start PostgreSQL 18 with Testcontainers, so Docker must run (`docs/context/local-setup.md`); `ServerModeEndToEndTest` and `ArtemisVideoOutboxTest` start an embedded ActiveMQ Artemis broker (`artemis-jakarta-server`, test scope) |
| Lint / format | n/a | No lint or format plugin exists in `pom.xml` |
| Knowledge-base check | `bootstrap/check.sh` | Run in the knowledge base root, before you open a pull request |
| Knowledge-base index | `bootstrap/check.sh --index` | Run after you add, rename, or retitle a document |
| Dashboard UI: install | `npm ci` in `ui/` | Node 22 and npm 10; Maven does not need Node |
| Dashboard UI: tests | `npx ng test --watch=false` in `ui/` | Vitest with jsdom |
| Dashboard UI: coverage | `npx ng test --watch=false --coverage` in `ui/` | Writes `ui/coverage/`; fails below 90 % of statements, functions and lines or 85 % of branches (`ui/angular.json`, `coverageThresholds`); CI runs it |
| Dashboard UI: build | `npx ng build` in `ui/` | Writes `ui/dist/mb2e-dashboard/browser/` with the base `/dashboard/` |
| Dashboard UI: local run | `npx ng serve` in `ui/` | Proxies `/api`, `/oauth2` and `/login/oauth2` to `localhost:8080` (`ui/proxy.conf.json`) |

No Maven wrapper exists. The commands `./mvnw ...` do not work in this repository.

The command `mb2e run` works only after the user adds the shell function from
`README.md:90` to `~/.zshrc`. An agent shell does not have this function.

## Longer recipes

### Run a single test

```bash
mvn -q test -Dtest=RemoteGuardTest
mvn -q test -Dtest='BuildServiceTest#aMissingVaultIsRefusedAndNamesThePath'
```

### See what the build selects, with no write

```bash
java -jar target/mb2e.jar build
java -jar target/mb2e.jar build --json
```

### Override one setting for one run

```bash
export SPRING_APPLICATION_JSON='{"mb2e.tag":"draft-ready"}'
```

Source: `README.md:157`. Command-line arguments never change the configuration (`README.md:160`).

### Produce a release artifact

```bash
mvn -q clean verify
ls target/mb2e.jar
```

The repository defines no release procedure and no version tag. The jar is the only artifact.

## Versions that matter

True on 2026-11-13.

| Component | Pinned version | Where it is pinned |
|---|---|---|
| Java | 25 | `pom.xml:20` |
| Spring Boot | 3.5.16 | `pom.xml:10` |
| Spring Shell | 3.4.3 | `pom.xml:21` |
| Project | 0.1.0-SNAPSHOT | `pom.xml:16` |
| Maven | 3.9 or later, not pinned | `README.md:71` |
| Angular | 22.3 | `ui/package.json` |
| Node / npm | 22 / 10, not pinned | local machine on 2026-11-26 |

## Continuous integration

- `.github/workflows/knowledge-base.yml` runs `bootstrap/check.sh` on a pull request and on a push to `main`.
- `.github/workflows/dashboard-ui.yml` runs the UI tests and the UI build on a change under `ui/`.
- No workflow builds or tests the Java code.

## What could not be verified

- On 2026-11-13 the agent ran `mvn -q clean verify`: exit code 0, 135 tests in 23 classes, 0 failures, 0 errors.
- The syntax `-Dtest=...` is standard Maven Surefire syntax. The agent did not run it in this repository.
- The knowledge-base workflow runs on GitHub only after the folders `.github/`, `bootstrap/` and `docs/` reach the remote.

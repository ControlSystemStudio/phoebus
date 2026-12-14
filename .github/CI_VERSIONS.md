# CI version pins

Some versions used by CI are pinned manually and must be kept current. This
file is the checklist of what needs periodic review and where each pin lives.

| What | Version | Defined in | Notes |
|------|---------|------------|-------|
| Java (JDK) | `25` | `.github/actions/setup-java/action.yml` | Single source of truth for the CI JDK. Keep `maven.compiler.source`/`maven.compiler.target` and `openjfx.version` in `pom.xml` and the `eclipse-temurin` JRE major in service Dockerfiles aligned when adopting a new LTS. |
| Elasticsearch | `8.11.2` | `.github/workflows/_integration-test.yml`, `services/save-and-restore/docker-compose.yml`, and `services/docker-compose-kafka-elastic-mongodb.yml` | Update these pins together. Also review the separate `8.2.0` pin in `services/alarm-logger/src/test/resources/docker-compose.yml`. Dependabot leaves all Compose Elasticsearch pins unchanged. |

## Automatically maintained

GitHub Action versions (the `uses:` refs in `.github/workflows/*` and
`.github/actions/**`) are bumped by Dependabot — see `.github/dependabot.yml`.
These do **not** need manual tracking here. Dependabot also checks Dockerfile
base images and Compose service images, subject to the exceptions above.

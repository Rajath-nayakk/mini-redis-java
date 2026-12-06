# Contributing to MiniRedis Java

Thank you for contributing to **MiniRedis Java**!

## Development Prerequisites

- **Java**: JDK 21 LTS
- **Build & Test**: `./mvnw clean verify` (Linux/macOS) or `.\mvnw.cmd clean verify` (Windows)

## Contribution Guidelines

1. Keep pull requests focused on a single feature, command group, bug fix, or documentation update.
2. Add JUnit 5 unit/integration tests under `src/test/java/` covering new commands, `-WRONGTYPE` checks, boundary conditions, and AOF replay/rewrite persistence.
3. Run the full Maven verification suite (`.\mvnw.cmd clean verify`) so compilation, unit/integration tests, and JaCoCo coverage succeed cleanly before opening a PR.
4. Preserve RESP2 protocol compatibility and core JDK zero-external-runtime-dependency architecture.

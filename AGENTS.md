# AGENTS.md

Instructions for AI coding agents working in this repository.

## What this repo is

FreeTV is an Android app (Kotlin, Jetpack Compose, single `:app` module,
`com.github.shirorikka.freetv`). It is currently at the generated-project scaffold stage.

## Agent skills

### Issue tracker

GitHub Issues in [`ShiroRikka/FreeTV`](https://github.com/ShiroRikka/FreeTV) (public), via the `gh` CLI. See `docs/agents/issue-tracker.md`.

### Triage labels

The five canonical triage roles, each label string equal to its name: `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: one `GLOSSARY.md` at the repo root plus `docs/adr/`. See `docs/agents/domain.md`.

## Conventions

- Build with `./gradlew`. Run unit tests with `./gradlew test`.
- Keep `local.properties` and any credentials out of source control; they are already gitignored.
- Prefer the package/module layout already in place rather than introducing new top-level modules.
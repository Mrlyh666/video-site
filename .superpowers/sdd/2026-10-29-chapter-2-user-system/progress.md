# SDD ledger — plan: docs/superpowers/plans/2026-10-29-chapter-2-user-system.md

## Pre-flight scan

- Task 1 SecurityConfig references JwtAuthenticationFilter (Task 2) — Ruling: Task 1 creates SecurityConfig with security rules but WITHOUT filter reference; Task 2 creates filter and adds it to SecurityConfig. Each task compiles independently.
- Task 4 UserService.register consumed by Task 5 UserService.login — consistent, both in UserService.
- Task 5 LoginResponse (token, userId, username) consumed by Task 7 frontend store — consistent field names.
- Task 6 GET /api/users/{id} and PUT /api/users/profile consumed by Task 8 frontend profile — consistent paths.
- Task 1 deps (spring-security, jjwt) and JWT config in application.yml — already present from Chapter 1. Task 1 only needs to update SecurityConfig endpoint rules.

## Rulings

- Ruling: Continue on master branch instead of worktree — Chapter 1 ran on master, dev servers (frontend:3000, backend:8080) running from main directory, user wants continuous execution with visible progress for learning project. Cost if wrong: no isolated branch for PR workflow; low for single-developer learning project.

## Later ruling (supersedes the above for future chapters only)

- Ruling: From ch23 onward, switch to per-chapter `git worktree` workflow. `master` is kept as a clean baseline (working tree always clean); each new chapter branches out an independent worktree + branch `chapter-<N>-<topic>` from master. A worktree that goes wrong can be deleted entirely without affecting master. Tooling: `scripts/new-chapter-worktree.sh`; workflow doc: `dev-notes/worktree-workflow.md`. Existing chapters (ch01–ch22) stay on master unchanged. This supersedes the "continue on master" ruling above for all subsequent chapters; the historical decision stands as-is for chapters 1–22.

# Arohi AI — Self-Improvement & Auto-Fix Engine

Status: approved implementation specification. This document is not a claim that the engine is already implemented.

## Goal
The Owner can tell Arohi in natural Hindi or English to inspect and improve the website, Android app, backend, or a named feature. Arohi should turn that instruction into a tracked engineering task, inspect the actual project, prepare a safe change, run checks, and report evidence.

Example Owner request:
- "Arohi, website ka interface mujhe pasand nahi. Khud audit karo, ek premium redesign propose karo, preview banao aur test karo."

## Required workflow
1. **Understand** — identify target (website, Android, backend, or all), user-visible problem, expected result, and constraints. Ask one concise question only when an essential requirement is missing.
2. **Inspect** — read the current repository and relevant runtime/configuration. Never assume a feature or file exists. Record the base commit and files inspected.
3. **Plan** — create a task with scope, acceptance criteria, risks, affected files, and rollback path. For visual work, create a design brief and preview before replacing the current UI.
4. **Branch** — create an isolated branch or pull request. Never experiment directly on the production branch for complex changes.
5. **Implement** — use narrowly scoped patches. Do not rewrite unrelated files. Keep secrets out of client code and logs.
6. **Test** — run relevant lint, unit, integration, accessibility, security, and build checks. For Android, build the APK. For the website, run static checks and deploy a preview where supported.
7. **Review** — compare the result with acceptance criteria; inspect diffs for unrelated changes, regressions, secret leakage, unsafe permissions, and broken endpoints.
8. **Approval gate** — show the Owner a plain-language summary, preview, files changed, tests, risks, and rollback plan. Require explicit approval before merging to production, publishing/deploying, changing secrets or permissions, deleting data, or performing other consequential actions.
9. **Apply & verify** — after approval, merge/deploy using the connected provider; verify the resulting deployment/build rather than merely assuming success.
10. **Report** — show status (queued/running/blocked/awaiting approval/failed/completed), commit/build/deployment identifiers, test results, and any remaining limitations.

## Permission and security model
- The Owner is the final authority. Arohi is the manager and must never grant itself new privileges.
- The client app must never contain a GitHub personal access token, Cloudflare API token, or provider secret.
- Use a narrowly scoped GitHub App installation or OAuth authorization, with short-lived server-side tokens and repository allow-listing.
- Keep provider credentials only in backend secret storage. Never ask the Owner to paste secrets into chat.
- Require explicit, revocable authorization for repository read/write, workflow execution, preview deployment, and production deployment as separate scopes.
- Production deploy, merge, secret changes, permission changes, destructive migrations, and data deletion always require fresh explicit Owner approval.
- No arbitrary shell command execution from model output. Use a fixed allow-listed task runner and sandboxed CI.
- Log who/what changed each file, when, why, base commit, patch, checks, approvals, and rollback reference.
- Rate-limit tasks, cap retries, detect conflicting file edits, and stop on unexpected repository changes.
- Provide pause/cancel/revoke controls. Revoking access must stop future operations.

## Architecture
- Website and Android app send an authenticated improvement request to the backend.
- Backend creates a task record and queues it; a task orchestrator coordinates planner, repository inspector, coder, tester, and reviewer roles.
- A GitHub App (or equivalent narrowly scoped integration) reads the approved repository, creates a branch, commits a patch, and opens a pull request.
- GitHub Actions runs fixed CI workflows. The engine reads test/build results and attaches them to the task.
- Website preview deployments are isolated from production. Android builds are artifacts for Owner review.
- The Owner approves a reviewed PR and production deployment separately.
- Task state and audit log are stored server-side; the clients display progress and approval prompts.

## Initial supported scope
- Repository inspection and diagnostics.
- UI/UX audit and design proposal.
- Create a preview branch and proposed website changes.
- Android source changes and APK build for review.
- Bug-fix proposals with tests and rollback references.

## Not allowed
- Self-approval or silent production deployment.
- Self-granting permissions or modifying the permission system to bypass approval.
- Editing Cloudflare production code/secrets without an authorized Cloudflare integration and explicit approval.
- Claiming a fix succeeded when checks or deployment verification failed or were not run.
- Making broad redesign changes based only on a vague instruction without a preview and acceptance criteria.

## Current integration blockers to resolve before claiming functionality
- The repository currently contains the website and Android client source, but the Cloudflare Worker source is not present in this repository.
- The current chat API is a chat endpoint; it does not itself provide repository-editing, task-queue, CI orchestration, or deployment capabilities.
- A secure GitHub App/OAuth integration and a backend task-orchestration API must be implemented and configured.
- Cloudflare Worker access must be authorized separately; a GitHub connection alone does not grant Cloudflare access.

## Acceptance tests
- Owner asks for a UI audit: engine inspects current files and returns a concrete findings report with evidence.
- Owner asks for a redesign: engine produces an isolated preview without changing production.
- Owner rejects preview: production remains unchanged and task is marked rejected.
- Owner approves preview: merge/deploy is performed only within the approved scope and then verified.
- CI fails: task is marked failed/blocked; no production deployment occurs.
- Permission revoked: subsequent repository writes and deploy actions are denied.
- Every change is traceable to an Owner request, patch, tests, and approval.

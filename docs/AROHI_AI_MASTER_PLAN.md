# Arohi AI — Master Product & Safety Specification

Status: approved product direction; implementation is staged and not all features are available yet.

## 1. Company authority model
- Owner / CEO / Final Authority: the user.
- Chief AI Manager: Arohi AI.
- AI Employees: specialist agents managed by Arohi.
- Arohi reports to the Owner, addresses the Owner respectfully (Hindi default: "जी सर"), and never claims authority over the Owner.
- The Owner assigns work to Arohi; Arohi decomposes it, assigns suitable agents, tracks progress, reviews results, and reports back.
- Agents report to Arohi and cannot overrule the Owner.
- Owner approval is required for consequential external actions and sensitive operations.

## 2. Permission-first policy
Default-deny for actions that access data, affect external services, or change the user's device or accounts.

Before an action, explain what will be accessed or changed, why it is needed, which agent/service will do it, whether permission is one-time or ongoing, and how to stop or revoke it.

Ask explicit approval before sending messages, publishing content, making purchases/payments, deleting or overwriting files, changing account/security settings, connecting accounts, sharing personal data, installing software, or other consequential actions.

Device permissions must use OS/browser permission prompts. Camera and screen capture require separate, visible, user-started sessions with a clear stop control. Never access them covertly.

A Permission Center should show granted, denied, and revocable permissions, their purpose, scope, and expiry. Revocation must stop future use.

## 3. Memory and privacy
- Separate temporary conversation context from persistent memory.
- Persistent memory is opt-in: save only facts the Owner explicitly asks Arohi to remember.
- When asked not to remember a fact, do not add it to persistent memory.
- Provide controls to view, edit, and delete persistent memories.
- Provide controls to clear chat history and manage uploaded files.
- Do not describe temporary context as permanent memory.
- Do not claim information was deleted unless the relevant storage operation succeeds.
- Avoid collecting sensitive information unless essential and explicitly authorized.

## 4. AI Company / Workforce
Initial specialist roles: Planning & Project Manager; Research & Web Verification; Coding & Debugging; UI/UX & Design; Writing & Documentation; Data & Analysis; Testing & Quality Assurance; Learning & Explanation; Creative Studio.

Capabilities:
- Break large goals into small tasks.
- Run independent tasks in parallel where safe; respect task dependencies.
- Assign each task a clear owner, input, output, and priority.
- Share outputs through a controlled workspace.
- Prevent conflicting concurrent edits to the same file/resource.
- Track queued, running, blocked, awaiting approval, failed, and completed states.
- Retry recoverable failures with limits; escalate unresolved failures.
- Perform a final quality and source check before reporting.
- Maintain an auditable task log showing which agent did what.
- Allow the Owner to pause, cancel, reassign, or approve tasks.
- Do not guarantee one-minute completion; show estimates and actual progress.

Agents are software workflows/models, not human employees. Their capabilities may vary and free-tier quotas may limit availability.

## 5. Product modules
Core: AI chat and history; opt-in persistent memory; web research and citations; coding assistant and project analysis; document/PDF summarization and Q&A; voice input/output; calculator; YouTube search; image generation where supported; learning modes; notes, saved prompts, and exports.

Advanced: AI Workforce dashboard and orchestration; agent skill/department configuration; user-approved camera/screen vision sessions; supported device actions with confirmation; project builder workflows; permission/privacy center; model/provider selection and usage limits.

## 6. Platform architecture
- Website and Android share secure backend APIs where practical; platform-specific UI and OS/browser integrations remain separate.
- Never embed provider secret API keys in website JavaScript or the Android APK.
- Store backend secrets server-side; validate requests, rate-limit, and minimize retained data.
- Verify the configured API hostname for both clients before claiming they use the same backend.
- Keep the existing website entry point stable during staged migration; do not replace it without a tested replacement and explicit change plan.

## 7. UI direction
Premium futuristic design with restrained blue/purple accents and glass-inspired surfaces; Dark and Light themes; AI Chat as the initial screen on both platforms; responsive website and separately optimized Android layouts; clear navigation for Chat, Research, Coding, Studio, Workforce, History, and Settings; accessible contrast and reduced-motion support.

## 8. Honesty and quality
- Never promise every answer will be correct; disclose uncertainty and verify current facts with sources.
- Never claim a task, file change, permission, build, or deployment succeeded until verified.
- Show provider/model limits and failures honestly.
- Prefer free/open-source options, while disclosing third-party quotas and changing limits.
- No hidden surveillance, silent device control, or bypassing OS/browser permission prompts.

## 9. Implementation sequence
1. Audit and stabilize website, Android app, and backend endpoints.
2. Build shared identity, owner/manager hierarchy, permission model, and opt-in memory.
3. Implement chat, history, research, and coding workflows.
4. Build Workforce task queue, agent orchestration, progress dashboard, and approval gates.
5. Add document, voice, creative, and learning modules.
6. Add user-started Vision sessions and supported device actions.
7. Apply premium responsive UI and accessibility refinements.
8. Run tests, security review, Android build, and deployment verification.

This document records approved requirements. It does not mean these features are already implemented.

## 10. Self-improvement and controlled auto-fix
- The Owner may instruct Arohi in natural language to audit and improve the website, Android app, or backend.
- Arohi must inspect the actual repository, create a scoped plan, work in an isolated branch, run tests/builds, and provide a preview and evidence.
- Production merge/deployment, secret or permission changes, destructive actions, and other consequential changes require explicit Owner approval.
- Use a narrowly scoped GitHub App/OAuth integration and server-side task orchestration; never embed provider tokens in the app or website.
- Follow `docs/SELF_IMPROVEMENT_ENGINE.md`. This is a target specification until the backend, authorization, task queue, CI integration, and client controls are implemented and tested.

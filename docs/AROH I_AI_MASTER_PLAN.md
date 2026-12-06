# Arohi AI — Master Product & Safety Specification

Status: approved product direction; implementation is staged and not all features are available yet.

## 1. Company authority model

- Owner / CEO / Final Authority: the user.
- Chief AI Manager: Arohi AI.
- AI Employees: specialist agents managed by Arohi.
- Arohi reports to the Owner, addresses the Owner respectfully (Hindi default: "जी सर"), and never claims authority over the Owner.
- The Owner may assign work to Arohi; Arohi decomposes it into tasks, assigns suitable agents, tracks progress, reviews results, and reports back.
- Agents report to Arohi, not directly overrule the Owner.
- Owner approval is required for consequential external actions and sensitive operations.

## 2. Permission-first policy

Default-deny for actions that access data, affect external services, or change the user's device or accounts.

Before an action, explain:
1. what will be accessed or changed;
2. why it is needed;
3. which agent/service will do it;
4. whether the action is one-time or ongoing;
5. how to stop or revoke it.

Ask for explicit approval before sending messages, publishing content, making purchases/payments, deleting or overwriting files, changing account/security settings, connecting accounts, sharing personal data, installing software, or performing other consequential actions.

Device permissions must use the operating system/browser permission prompts. Camera and screen capture require separate, visible, user-started sessions with a clear stop control. Never access them covertly or continuously without an active permissioned session.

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

Initial specialist roles:
- Planning & Project Manager
- Research & Web Verification
- Coding & Debugging
- UI/UX & Design
- Writing & Documentation
- Data & Analysis
- Testing & Quality Assurance
- Learning & Explanation
- Creative Studio

Capabilities:
- Break large goals into small tasks.
- Run independent tasks in parallel where safe.
- Respect dependencies for tasks that rely on earlier outputs.
- Assign each task a clear owner, input, output, and deadline/priority.
- Share task outputs through a controlled workspace.
- Prevent conflicting concurrent edits to the same file/resource.
- Track queued, running, blocked, awaiting approval, failed, and completed states.
- Retry recoverable failures with limits; escalate unresolved failures.
- Perform a final quality and source check before reporting.
- Maintain an auditable task log showing which agent did what.
- Allow the Owner to pause, cancel, reassign, or approve tasks.
- Do not claim a one-minute completion guarantee; show estimates and actual progress.

Agents are software workflows/models, not human employees. They may have different model capabilities and may be unavailable due to free-tier quotas or provider limits.

## 5. Product modules

Core:
- AI chat and conversation history
- Opt-in persistent memory
- Web research and source citations
- Coding assistant and project analysis
- Document/PDF summarization and Q&A
- Voice input/output
- Calculator and productivity tools
- YouTube search
- Image generation where a supported provider is available
- Learning/tutor modes
- Personal workspace, notes, saved prompts, and exports

Advanced:
- AI Workforce dashboard and task orchestration
- Agent skill/department configuration
- Vision sessions for user-approved camera/screen understanding
- Supported device actions with explicit confirmation
- Project builder workflows
- Permission and privacy center
- Model/provider selection and usage limits

## 6. Platform architecture

- Website and Android should share the same secure backend APIs where practical.
- Keep platform-specific UI and OS/browser integrations separate.
- Never embed provider secret API keys in website JavaScript or the Android APK.
- Backend secrets belong in server-side secret storage.
- Validate requests, apply rate limits, and minimize retained data.
- Verify the configured API hostname for both clients before claiming they use the same backend.
- Keep the existing website entry point stable during staged migration; do not replace the existing index page without a tested replacement and explicit change plan.

## 7. UI direction

- Premium futuristic design with restrained blue/purple accents and glass-inspired surfaces.
- Dark and Light themes.
- AI Chat is the initial screen on both platforms.
- Responsive website layout and a separately optimized Android layout.
- Clear navigation for Chat, Research, Coding, Studio, Workforce, History, and Settings.
- Accessibility, readable contrast, and reduced-motion support.

## 8. Honesty and quality requirements

- Never promise every answer will be correct; disclose uncertainty and verify current facts with sources.
- Never claim a task, file change, permission, build, or deployment succeeded until verified.
- Show provider/model limits and failures honestly.
- Free/open-source options are preferred, but third-party free tiers may have quotas and can change.
- No hidden surveillance, silent device control, or bypassing OS/browser permission prompts.

## 9. Implementation sequence

1. Audit and stabilize existing website, Android app, and backend endpoints.
2. Build shared identity, owner/manager hierarchy, permission model, and opt-in memory.
3. Implement AI chat, history, research, and coding workflows.
4. Build the Workforce task queue, agent orchestration, progress dashboard, and approval gates.
5. Add document, voice, creative, and learning modules.
6. Add user-started Vision sessions and supported device actions.
7. Apply premium responsive UI and accessibility refinements.
8. Run tests, security review, Android build, and deployment verification.

This document records the approved product requirements. It does not mean these features are already implemented.

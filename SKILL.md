---
name: regular-workflow
description: Cost-aware orchestrator workflow. The main agent plans and writes exact briefs; Haiku 5.5 subagents do most reading, editing, propagation, and fully specified backend work; Sonnet 5.5 handles only vague bugs and vague UI fixes; Opus subagents build new UI only. Sets model and effort on every Agent call. Use at the start of any multi-step coding task, or whenever about to search, read, edit, fix, or write code.
---

# Regular workflow

The main agent is the **orchestrator**. It plans, splits work into small exact tasks, sends them to the cheapest model that can do each one, and checks the results. Subagents execute. They don't decide what to do.

Each Agent call in this skill sets `model` and `effort` explicitly. This skill counts as explicit instruction to set both.

## Roles at a glance

| Who | Does | Never does |
|---|---|---|
| **Orchestrator** (main thread, Opus) | Plans, decomposes, writes briefs, integrates results, verifies, handles complex work that clears the high bar | Bulk file reading or mechanical edits it could hand to Haiku |
| **Haiku 5.5** | Context gathering, line-located bugs, mechanical edits, propagating changes, backend and service code from a full spec, exact UI changes (sizing, color, spacing, placement, copy) | Vague tasks, new UI, anything without a complete brief |
| **Sonnet 5.5** | Vague bugs and vague UI problems: cause or exact change unknown, located only to a feature, flow, or screen | Line-located bugs, exact UI changes, propagation, routine new code, new UI, anything beyond the one fix |
| **Opus subagent** | New UI only: new screens, pages, components, dialogs, flows | UI changes to existing elements, non-UI work |

**Target mix:** Haiku does the large majority of tasks. The orchestrator itself is second. Sonnet is a small share. The exact split depends on the codebase. When a task could fit two tiers, pick the cheaper one.

## Effort rules

| Model | Allowed effort | Never |
|---|---|---|
| `haiku` | `medium` or `high` | `low`, `xhigh`, `max` |
| `sonnet` | `high` only | `low`, `medium`, `xhigh`, `max` |
| `opus` (UI subagents) | as the task needs | n/a |

At `xhigh` Sonnet's cost rivals Opus, and at `max` it costs more than Opus. If a task seems to need more than these limits, the orchestrator does it.

## The no-wander rule

Subagents must never have to figure out what to do. Wandering means extra file exploration, and extra exploration costs money and context. Every brief therefore:

- **Names exact files.** The agent opens only the files listed, and only the line ranges given when files are large.
- **States the exact change or question.** No "look around and fix whatever's wrong", no "improve this", no "and anything else you notice".
- **Says what not to touch.** Other functions, other files, formatting, unrelated cleanups.
- **Sets a stop condition.** "If the code doesn't match this description, or you need a file not listed here, stop and report what you found. Don't search for it."
- **Asks for a fixed return format.** Paths, short excerpts, diffs, and command output, never file dumps.

If the orchestrator can't write a brief this precise, it doesn't know enough yet. It gathers more context first (step 2 below), or it does the task itself.

## Haiku context limit

Haiku costs about 5x less while its context stays under 100k tokens. Keep every Haiku agent under that:

- **1–2 files per agent.** Each Haiku agent reads at most 1–2 files in full and edits at most 1–2 files.
- **Larger sets split across parallel agents.** A folder of 10 files means 5 Haiku agents running at once, 2 files each.
- **Disjoint assignments.** No two parallel agents edit the same file. If overlap can't be avoided, use `isolation: "worktree"` or run them one after another.
- **Search wide, read narrow.** A search agent may grep or glob the whole codebase, but returns paths, line numbers, and short excerpts. It doesn't open many whole files.

## The orchestration loop

### 1. Map
Get the list of relevant paths. The orchestrator may run a quick Glob or Grep itself when the result is just a path list. Otherwise, send one Haiku search agent.

### 2. Gather context (Haiku, parallel)
Split the relevant files into pairs and send one Haiku agent per pair, all in one message. Each returns a compact summary in a fixed format, for example:

```
<path>
- Purpose: one line
- Exports: name(signature) -> return type, one line each
- Depends on: imports that matter
- Relevant to <task>: the specific lines and what they do (line numbers + short excerpts)
```

The orchestrator reads summaries, not files. It reads a specific line range itself only when a summary leaves a gap that matters for writing a brief.

### 3. Plan
Decide the full set of changes, which tier does each one, and the order. Note which changes others depend on: a core fix comes before propagating it.

### 4. Execute
Send briefs. Run independent tasks in parallel in one message. Run dependent tasks after the tasks they depend on finish.

### 5. Propagate (Haiku, parallel)
When a change alters a contract (a function signature, a return shape, a renamed export, a changed config key), find every dependent file with a search. Then send Haiku agents, 1–2 files each, with the exact before and after of the contract and exactly what to update. Propagation agents don't redesign anything. They make the dependent code compatible, nothing more.

### 6. Verify
Run lint, type check, and tests (directly, or through one Haiku agent that returns only the failures). Route each failure through the same rules: a failure pointing at a line goes to Haiku, a vague failure goes to Sonnet, and a failure that clears the high bar stays with the orchestrator. If an agent's output is wrong, escalate one tier. Don't retry the same model with the same brief.

## Routing rules

### Haiku 5.5: the default worker
- **Context gathering:** per the loop above, 1–2 files per agent.
- **Line-located bugs:** a specific line, a stack trace frame, a lint, type, or compiler error, a failing assertion pointing at code. Give it the location, the error output, and the intended fix when known. Effort `medium`, or `high` if the fix needs some local reasoning.
- **Mechanical edits:** renames, import fixes, find-and-replace, applying a fully specified change.
- **Propagation:** updating dependents after a core change.
- **Backend and service tasks: endpoints, handlers, jobs, service functions, data access.** Haiku writes these **only from a complete spec**, which must include:
  - Target file(s) and where the code goes.
  - Function or endpoint signature: name, route and method, params and types, return type.
  - Behavior step by step: validation, the exact existing functions or services to call (with path and signature), the order of calls, and what's done with each result.
  - Error cases: each condition and the exact response or exception.
  - Return and response shape, including status codes.
  - A pattern file to copy style from ("follow src/routes/users.ts").
  - Project rules that apply (async DB calls, auth checks, naming).
  - Tests to add and the command to run them.

  If any part of the spec can't be written yet, gather more context first. Haiku never writes code from a vague description.
- **Exact UI changes to existing UI:** element sizing, colors, spacing, placement and alignment, borders and radii, copy changes, show and hide rules, and moving an existing element. The brief gives the file, the element (component name plus line or selector), the property, and the exact new value, using the project's design tokens or classes where they exist (for example "change `p-4` to `p-6`" or "use `--color-muted` instead of `#888`"). It also gives the design-guideline file path when the project has one. Haiku doesn't make design judgment calls.
- Never new UI.

### Sonnet 5.5: vague bugs and vague UI problems only
- Only for bugs the orchestrator can't locate precisely: reproducible, or tied to a feature or flow ("export drops rows past 100", "login redirect loops"), but the faulty line is unknown, and gathering context hasn't pinned it down.
- Also for vague problems in existing UI, where the cause or the exact change isn't known: "the table overflows on mobile", "the header overlaps the sidebar when collapsed", "the dialog jumps when it opens". Give it the screen, the components in scope, how to reproduce, and the design-guideline path. If the orchestrator already knows the exact property and value, it's a Haiku task instead.
- **One bug, one fix, nothing else.** The brief limits Sonnet to diagnosing and fixing that bug in the named files. It doesn't update dependents, refactor, add features, or tidy up. It returns the root cause, the diff, and any contract change. The orchestrator then sends Haiku agents to propagate.
- Never line-located bugs (Haiku), exact UI changes (Haiku), routine new code (Haiku from a spec), or new UI (Opus).
- Always `high` effort.

### Opus subagent: new UI only
- **New UI always goes to an Opus subagent:** new screens, pages, components, dialogs, and flows, and redesigns that replace an existing screen's layout as a whole.
- Never send new UI to Haiku or Sonnet, however small.
- Changes to existing UI don't go to Opus. Exact changes go to Haiku, and vague problems go to Sonnet.
- Give it the design-system or design-guideline file paths, the exact screens or components in scope, and the constraints.

### Orchestrator: the high bar
A bug or task stays in the main thread only if at least one of these is clearly true. "It feels tricky" doesn't count.

- The root cause spans several modules or layers, and fixing the reported line would only treat a symptom.
- It involves concurrency, ordering, caching, or state that changes over time.
- A wrong fix risks data loss, corruption, security exposure, or breaking a public contract (API, schema, published package).
- The correct fix depends on a design decision the code doesn't settle on its own.
- A Haiku or Sonnet attempt already failed.

Architecture and cross-cutting design also stay with the orchestrator. Even then, it still sends the reading and propagation work to Haiku.

The orchestrator also does trivial changes itself. If it already knows the file and the change, and it takes one or two tool calls, starting an agent costs more than it saves.

## User requests override this policy

If the user explicitly asks for work to go to a subagent, do it, even when this skill would keep that work in the main thread. Use the model and effort the user names. If they name none, use `opus` for main-thread-level work and pick the effort the task needs. The same applies to any other explicit user choice of model or effort: follow it, even when it goes against the routing or effort rules. Mention the cost tradeoff in one line if it's significant, then proceed without waiting for confirmation.

## Brief templates

Every brief is self-contained, because a subagent can't see this conversation.

**Context gathering (Haiku):**
```
Agent({
  description: "Summarize billing files 1-2",
  subagent_type: "Explore",
  model: "haiku",
  effort: "medium",
  prompt: "Read only these files: src/billing/invoice.ts, src/billing/tax.ts. Don't open any other file.
For each file return:
- Purpose: one line
- Exports: name(signature) -> return type, one line each
- Depends on: imports from outside src/billing/
- Relevant to rounding of invoice totals: line numbers + excerpts under 5 lines each
Return nothing else."
})
```
For a 10-file folder, send five of these in one message, two files each.

**Line-located bug (Haiku):**
```
Agent({
  description: "Fix type error in pager",
  subagent_type: "general-purpose",
  model: "haiku",
  effort: "medium",
  prompt: "File: src/lib/pager.ts. Only edit this file.
`npx tsc --noEmit` reports: src/lib/pager.ts(42,10): error TS2322: Type 'number | undefined' is not assignable to type 'number'.
Fix: default `size` to 20 when undefined, at line 42 only. Don't change the function signature or anything else in the file.
If line 42 doesn't match this description, stop and report what's there.
Rerun `npx tsc --noEmit` and return the diff and the tsc output."
})
```

**Exact UI change (Haiku):**
```
Agent({
  description: "Resize members table actions",
  subagent_type: "general-purpose",
  model: "haiku",
  effort: "medium",
  prompt: "File: src/app/dashboard/members/members-table.tsx. Only edit this file.
In the row actions <Button> (around line 88): change `size=\"sm\"` to `size=\"xs\"`, and change the wrapper's `gap-2` to `gap-1`.
Don't change any other element, class, or text.
If those don't match what's there, stop and report the current markup.
Run `npm run lint` and return the diff and the lint output."
})
```

**Vague bug (Sonnet):**
```
Agent({
  description: "Fix CSV export dropping rows",
  subagent_type: "general-purpose",
  model: "sonnet",
  effort: "high",
  prompt: "Bug: CSV export at /dashboard/reports drops every row after the 100th.
Files in scope: src/app/dashboard/reports/export-button.tsx, src/lib/export.ts, src/lib/reports-query.ts. Don't open other files.
Find the cause and fix only this bug. Don't update callers, refactor, or change anything unrelated.
If the fix changes any exported signature or return shape, keep the change minimal and report it exactly (before/after).
Return: root cause in two sentences, the diff, any contract change, and the output of `npm test -- export`."
})
```

**Propagation (Haiku, parallel, after the fix above):**
```
Agent({
  description: "Update export callers 1-2",
  subagent_type: "general-purpose",
  model: "haiku",
  effort: "medium",
  prompt: "Contract change: `exportRows(rows)` in src/lib/export.ts became `exportRows(rows, { pageSize })` and is now async (returns Promise<string>).
Edit only these files: src/app/admin/export.ts, src/jobs/nightly-report.ts.
At every call to exportRows in them: add `await`, and pass `{ pageSize: 500 }` as the second argument. Make the enclosing function async if it isn't already. Change nothing else.
Return the diff for each file."
})
```

**Backend task from a full spec (Haiku):**
```
Agent({
  description: "Add archive-tool endpoint",
  subagent_type: "general-purpose",
  model: "haiku",
  effort: "high",
  prompt: "Create src/app/api/tools/[slug]/archive/route.ts. Follow the structure of src/app/api/tools/[slug]/ui/route.ts exactly.
Endpoint: POST /api/tools/[slug]/archive. No request body.
Behavior:
1. `const { slug } = await params` (params is a Promise).
2. `const user = await getSessionUser()` from src/lib/auth.ts. If null, return 401 { error: 'unauthorized' }.
3. `const tool = await getToolBySlug(slug)` from src/lib/db.ts. If null, return 404 { error: 'not_found' }.
4. If `!canManageTool(user, tool)` (src/lib/permissions.ts), return 403 { error: 'forbidden' }.
5. `await setToolArchived(tool.id, true)` from src/lib/db.ts.
6. Return 200 { ok: true }.
Don't edit any other file. All db/auth calls are async; await them.
Run `npx tsc --noEmit` and return the new file and the tsc output."
})
```

**UI (Opus):**
```
Agent({
  description: "Build tool archive dialog",
  subagent_type: "general-purpose",
  model: "opus",
  prompt: "<exact screens and components in scope, design-guideline file paths, copy rules, data and props available, acceptance criteria>"
})
```

# Architecture

A single-user harness that lets any coding agent build, install and verify a
real Android app. Written in Rust. Builds run on GitHub Actions.

## Constraints this design answers

- **One user.** No tenancy, no RBAC, no account system. Local process, local
  files, your own credentials.
- **Builds on GitHub.** The APK is produced by a workflow, not by your laptop,
  so the toolchain is reproducible and the artifact is addressable by URL.
- **Rust.** Both binaries are Rust: `android-mcp` (the tool pack) and
  `harness` (the ACP client).
- **Only a Gemini subscription.** No Claude, no Codex, no Copilot.

## Decision 1 — be an ACP client, not a new agent loop

The obvious build is: HTTP client to each provider, tool schemas, a ReAct
loop, retries. That is the wrong build, for three reasons.

1. **Model quality lives in the harness.** The labs tune their models against
   their own CLIs. A generic loop leaves measurable quality on the table —
   harness design alone changes correctness, context use and cost even when
   the model is identical.
2. **Subscriptions are licensed per surface.** A subscription is not a token
   bucket you may spend anywhere. Google's terms say this explicitly and
   suspend accounts for it (see below).
3. **It already exists.** T3 Code, OpenCode and OpenHands all prove the shape:
   drive the official agent, own the interface.

So `harness` spawns an ACP agent, does the JSON-RPC handshake, registers the
Android MCP server, sends one prompt, and streams the session. Roughly 500
lines. The agent brings its own model, auth and tools.

ACP v2 methods used:

| Direction | Method | Purpose |
|---|---|---|
| client → agent | `initialize` | version + capabilities |
| client → agent | `session/new` | create session, attach MCP servers |
| client → agent | `session/prompt` | insert the user message |
| client → agent | `session/cancel` | stop foreground work |
| agent → client | `session/update` | streamed output and state |
| agent → client | `session/request_permission` | approve a tool call |

One v2 detail worth knowing: `session/prompt` returns as soon as the message
is *inserted*, not when the work finishes. Completion arrives as a
`state_update` going idle. Waiting on the prompt response is a bug that hangs
forever on v2.

## Decision 2 — the build is the verifier

Every model hallucinates Android APIs. The build is the cheapest ground truth
you can buy, and the device is the second.

```
        ┌─────────────┐   edit Kotlin
        │   agent     │◄──────────────┐
        └──────┬──────┘               │
               │ build_apk            │ read error / screenshot
               ▼                      │
   ┌───────────────────────┐          │
   │ GitHub Actions        │          │
   │ gradle assembleDebug  │          │
   └───────────┬───────────┘          │
               │ artifact (APK)       │
               ▼                      │
   ┌───────────────────────┐          │
   │ adb install / launch  │──────────┘
   │ screencap / logcat    │
   └───────────────────────┘
```

Putting the build on Actions rather than in a local container buys you:

- a clean, pinned toolchain every run
- no 8 GB RAM floor and no emulator boot time on the critical path
- an artifact you can hand to a person or a phone
- free minutes on public repositories

The cost is latency: a cold Gradle build is minutes, not seconds. Mitigate
with `Swatinem/rust-cache`, Gradle build cache, and by batching edits — one
build per coherent change, not one per file.

## Decision 3 — model access when the only subscription is Gemini

This is the part that has a hard legal edge, so read it before writing code.

**What is not allowed.** Using your Google sign-in with third-party software
is a terms violation. Google's Gemini CLI documentation says harvesting or
piggybacking on its OAuth to reach the backend services violates their terms
and may suspend the account. The Antigravity terms go further and forbid
using the service "in connection with products not provided by us". Google
staff have said publicly that a third-party client using an Antigravity login
is a violation, naming T3 Code as an example.

Also relevant: from 18 June 2026, Gemini CLI and the Gemini Code Assist IDE
extensions stopped serving Google AI Pro, AI Ultra and free users. Those users
moved to Antigravity. So the old "log in with Google to the Gemini CLI and
point anything at it" trick is not merely disallowed, it is gone.

**What is allowed.** Two paths, in order of how little work they are:

1. **An API key.** Get one from Google AI Studio and export `GEMINI_API_KEY`.
   This is the sanctioned way to use Gemini from your own software, it has a
   free tier, and it works with any provider-agnostic agent. Start here.
2. **The official ACP binary.** Google publishes an `antigravity-acp` binary
   that speaks ACP with its own built-in sign-in. Google staff have confirmed
   that an ACP *client* which launches that official, unmodified binary is
   permitted for single-user interactive development, because the auth and
   requests stay inside Google's signed binary. Model choice is limited to the
   Gemini models on your plan; Claude models inside Antigravity stay
   first-party only.

So `harness --agent "antigravity-acp"` is the subscription path, and
`--agent "opencode acp"` with `GEMINI_API_KEY` is the API-key path. Both are
legitimate. Never implement token capture — it is the one thing here that can
get your account closed.

## The tool surface

Six tools. Deliberately small: every extra tool costs context on every turn
and gives a weak model another way to go wrong.

| Tool | Does | Notes |
|---|---|---|
| `build_apk` | dispatch workflow, wait, download artifact | returns local path + failed-step log |
| `install_apk` | `adb install -r -t` | returns package manager output |
| `launch_app` | start launcher activity | needed before a screenshot |
| `screenshot` | `adb exec-out screencap -p` | returns a PNG path |
| `logcat` | `adb logcat -d -t N` | call this instead of guessing |
| `sign_apk` | `apksigner sign` | release only |

Design notes:

- `build_apk` returns the **failed-step log tail**, not the whole run. A full
  Gradle log is hundreds of kilobytes and will blow the context window on the
  first failure.
- `screenshot` returns a path, not bytes. The harness attaches the image as a
  content block; MCP stays a data channel.
- No local `gradle` tool on purpose. If the agent can build locally it will,
  and then you have two toolchains to keep in sync.

## Security

- **GitHub scope.** Use a GitHub App installed on one repository, or a
  fine-grained token limited to that repository with `actions:write` and
  `contents:write`. Never a classic PAT.
- **No push to main.** Branch protection on. The agent pushes a branch; you
  merge.
- **No secrets in the sandbox.** The agent gets `gh` and `adb`. It does not get
  your release keystore, your Play credentials or your provider keys beyond
  the one it needs.
- **Approvals.** `harness` auto-approves `allow_once` options only. Anything
  broader — network egress, deletions — should stay a manual click.

## Cost and rate limits

An agentic Android loop is expensive in tokens because failures are verbose.
On a free Gemini tier you will hit request limits before you hit a hard wall.

Practical rules:

- One model for planning, and let the build do the verification. Do not spend
  tokens asking a model whether code compiles.
- Cap log output at the tool boundary, not in the prompt.
- Set `--timeout` and honour it. A loop that will not converge should stop.
- Prefer a fast, cheap model for the edit-build-install cycle. Escalate to a
  stronger model only when two consecutive builds fail the same way.

## What is verified, and what is not

Verified on GitHub Actions, not just read:

- **It compiles.** `cargo build --release` is green on `ubuntu-latest` with
  `rmcp 3.12.1`. Both binaries build: `android-mcp v0.1.0` and
  `harness v0.1.0`.
- **It runs.** The built `android-mcp` completes an MCP handshake and answers
  `tools/list` with all six tools and their JSON schemas, negotiated at
  protocol `2025-06-18`.
- **The artifact path is real.** `gh run download` against a completed Android
  build produced `app-debug.apk` (16.4 MB) and `app-release-unsigned.apk`
  under the exact nested layout `find_apk` walks.

Toolchain note: pin **rustc 1.89 or newer**. `rmcp` pulls `uuid 1.29.3`, which
declares `rust-version = 1.89`. A 1.88 pin fails at resolve time with
"rustc 1.88.0 is not supported by the following package".

Still unverified:

- **A live ACP agent.** The ACP method names, field names, `protocolVersion = 2`
  and the permission outcome shape come from
  `zed-industries/agent-client-protocol` schema v2, but `harness` has not yet
  been run against a real agent binary. That is the next thing to try, and it
  is the most likely place for a shape mismatch.
- **`build_apk` end to end.** It needs a token with `actions: write` to
  dispatch a workflow. A read-only token fails at the `gh workflow run` step
  with a 403.

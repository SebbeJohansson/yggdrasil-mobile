# Claude and Copilot usage

The desktop's Sindri keeps the ledger: every agent turn, every
`POST /v1/complete` call and every call a paired device reports, for Claude
and Copilot alike, with tokens (input with its cache reads and writes,
output, reasoning), cost (Claude's API-equivalent dollars, Copilot's AI
credits), model, and who asked (goal, agent, Ask conversation, feature,
device). The phone reads it from a machine reached directly, and reports its
own Claude calls to it so they count in that machine's Claude window.

Desktop side: `api/sindri.yaml` (`/v1/usage`, `UsageTotal`, `UsageEntry`)
and `sindri/usage.go`.

## What the phone shows

- **A goal's Usage card** (the goal dialog, under its parts): the total with
  its cache reads and writes, what developing the goal used apart from
  what its checks used (`byPurpose`; left out on a Sindri without it),
  Claude and Copilot apart, each part's agent,
  each feature that asked (agents, Norn's features, devices), and each
  model. `GET /v1/usage?goal=<id>`, read on opening and every 30 seconds;
  left out when Sindri doesn't answer it (an older Yggdrasil). A Copilot
  part also says its credits so far (the agent's `copilotCredits`).
- **An Ask chat's usage line**, under the chat: "Claude · 3 calls · 12k in ·
  2k out · $0.05"; a tap shows it all. From the machine's Sindri
  (`GET /v1/usage?session=phone-<chat id>`) when a machine answers the Ask
  tab, else (or when that Sindri has none to give) from the phone's own
  table. Nothing shows before the chat used any.
- **The meter** in Settings → Connection → Machines, per machine: "Claude
  42% of 5h window · Copilot 31 of 100 credits (Nov)"; with no budget set
  there, the tokens or credits alone. Amber from 80% of either budget.

## What the phone records and sends

- **The bridge** passes on what `claude -p --output-format json` said an
  answer used: `usage` (claude's own token names), `costUsd` and `model`
  ([claude-bridge.md](claude-bridge.md)). An older bridge leaves them out and
  nothing is recorded.
- **The `usage` table** (`core/Usage.kt`, database version 12): one row per
  answer, written by `ClaudeBridgeProvider`: `ref` (a UUID), `at`, engine
  `claude`, model, session (`phone-<chat id>` for an Ask chat, the same one a
  machine's Norn keeps the conversation under), feature (the request's
  purpose: chat, jobs, huginn…), tokens in (cache included), cache read and
  written, tokens out, cost, and `sent`. Sent rows are kept 90 days.
- **Sending** (`MachineService`): rows not sent yet go to the first machine in
  the list that answers and is not a work machine, as `POST /v1/usage
  {device, entries}` with the phone's name as Mímir knows it (`SagaSettings.device`, "phone" by default),
  500 at a time, marked sent once Sindri answers 200. It runs after each
  read of the machines (the Code tab, Inbox, Settings) and in the watchers'
  round every 15 minutes. Offline or refused, the rows wait; a ref sent twice
  counts once there. An older Sindri (404, 405) is left alone for an hour.

## Not built

- A page of its own with the last week by day, goal and caller (the data is
  there: `GET /v1/usage` without a goal or session).
- Copilot on the phone: the phone only calls Claude.

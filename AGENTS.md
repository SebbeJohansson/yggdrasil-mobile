# AGENTS.md

Notes for coding agents (and people) working on Yggdrasil Mobile: how it is
put together, how to build and ship it, what bit us, and where and why it
differs from the desktop [Yggdrasil](https://github.com/SebbeJohansson/yggdrasil).
The README is the user's guide; this is the builder's.

## What it is

One Android app (Kotlin, Jetpack Compose) that rebuilds the desktop's parts
to run on the phone alone. The desktop runs one process per part talking
HTTP; here every part is a **package in one app**, calling each other
directly. Parts keep their desktop names and jobs.

| Package | Job |
| --- | --- |
| `norn/` | chat, memory of facts, saved chats, promises |
| `gjallar/` | alerts: dedupe, severity, snooze |
| `hermodr/` | notifications, quiet hours, held messages, Focus |
| `dellingr/` | jobs on a clock (cron from words) |
| `huginn/` | rules reacting to notifications, meetings, alerts |
| `vedrfolnir/` | the phone's health: battery, storage, heat |
| `saga/` | sync with the desktop through Mímir; the Code tab |
| `nodes/` | your machines reached directly over the tailnet: each part at `https://<tailnet name>:<its port>` (`Machines.PORTS`) with that machine's owner token. Sindri's sessions in the Code tab (requests done at once), Gjallar's alerts in Inbox → Alerts (Seen, Snooze, Mute there), Ratatoskr's parts and the version against the newest Yggdrasil release (`YggReleases`), a machine's Norn answering the Ask tab when Settings → Assistant → Answered by names it (`NornSettings.answeredBy`, `ChatViewModel.sendToMachine`), its goals (`Goals`, list/new/start/resume; shipping a finished one, Approve, Stop and the machine's ship settings in `Ship`/`ShipSettingsUi`, the git and GitHub work staying Sindri's; a goal's models per phase and Auto (`GoalModels`, `Models`, `GoalModelsUi.kt`; the aliases, Auto's names and the fallback come from the machine's `GET /v1/models` as `ModelCatalog`, `ModelCatalog.BUILT_IN` for an older Sindri: sent as `models`/`autoModel` on create and PATCH, `resolvedModels` shown; Sindri owns the resolution order), the fresh goal check, Read session (the checking agent, `GoalCheck.agent`, opened like a part's), Check again, Ship anyway (force) and `/v1/settings/verify` in `Check`, its card in `GoalDialog`, its settings card `MachineVerifySettings`), Ask's Create goal (`GoalDrafts`, `MachineClient.makeGoal`, `MachineService.makeGoal`: on an answer whose ```goal block Norn wrote by Yggdrasil's guide for goals, `POST /v1/ask/goal` on that machine's Norn creates the draft goal), a goal's context files, pictures or any file (`GoalFile`, `Goals.checkFile`: Sindri's 10 MB / 8 limits; attached from the new-goal form with `MachineClient.addGoalFile` after the goal is created, listed in `GoalFilesCard`), a part's branch review: its diff by file (`GoalWork.fileDiffs`), Merge and, when the goal check holds it (`GoalWork.mergeHeldByCheck`), Merge anyway, and its before/after screenshots (`GoalWork.shotRows` pairs them by view; `ShotsUi.kt` draws them, fetched as bytes by `MachineClient.screenshot` and decoded into a `ShotCache` that lives as long as the goal dialog: no image library) and its sessions' transcripts (`Transcript`, a port of the widget's `transcriptView.ts`, read with `since` so an idle session costs a few bytes; its trace view, `Trace`/`TraceUi.kt`: the same JSONL as steps with gaps, tool durations, failures and output tokens, the reader's Trace toggle and, in Ask when a machine answers, a `TraceDialog` of the chat's `phone-<id>` session via `ChatViewModel.traceFetcher`. The dashboard builds its own from the same route; yggdrasil adds none). Claude and Copilot usage (`Usage`, `UsageUi.kt`): `MachineClient.usage` reads Sindri's ledger for a goal's Usage card, an Ask chat's usage line and the meter in Settings → Machines; the phone's own Claude calls (`core/Usage.kt`, the `usage` table, filled by `ClaudeBridgeProvider` from the bridge's answer) go to the first machine that answers in `MachineService.refresh` and the watchers' round (`reportUsage`), 500 at a time, kept until Sindri takes them (an older Sindri's 404/405 waits an hour). A machine whose `/health` says `work` is never read or driven |
| `ratatoskr/` | the watchdog over the parts (`Watchdog.kt`) and "Watching you", the rhythm notes (both Ratatoskr's on the desktop too) |
| `munin/`, `heimdall/`, `loki/` | the other watchers: outside systems, security, testing the watchers |
| `history/`, `today/`, `home/`, `boot/` | world tree, Today, launcher mode, boot sequence |
| `update/` | self-update from GitHub releases |
| `parts/` | Health and Performance screens |
| `core/` | database, Perf, process/disk/phone readers, loops |
| `llm/`, `model/` | Gemma via LiteRT-LM, the Claude provider and bridge client. The bridge itself (`assets/bridge/ygg_bridge.py`) also keeps the desktop's Hliðskjálf traces of every Claude Code session on the phone ([docs/claude-bridge.md](docs/claude-bridge.md#traces-hliðskjálf)) |
| `linux/` | Ygg's own Linux: Ubuntu under proot, its service, shell, sign-in |
| `ui/` | the HUD look: components, theme, Markdown |

`AppContainer` in `YggApp.kt` wires everything; screens get view models from
it (`MainActivity.kt`).

## Build, test, ship

- **Unit tests:** `./gradlew :app:testDebugUnitTest`. **Bridge tests:**
  `python3 bridge/test_ygg_bridge.py` (stdlib only, a fake `claude`, a
  file:// "GitHub"). `BridgeContractTest` runs the real bridge against the
  Kotlin client.
- **Needs** JDK 21 and the Android SDK (`platforms;android-37.2`). Cloud
  agent sessions usually have **no Android SDK**: you can't compile there.
  CI (`.github/workflows/build.yml`) compiles, tests and lints on every push
  to `main` and on pull requests; treat a green `main` build as the compile
  check, and read its log when it fails.
- **Release:** the APK is built and tested first; only its publish step
  waits for the owner's approval (`release` environment); an agent can start
  it but not approve it. Actions → release → Run workflow on `main` with a version
  (`0.23.0`); the workflow makes the tag. Pushing a tag from a cloud session
  fails at the proxy even when git says otherwise; run the workflow instead.
  It need not wait for `main`'s build: it skips tests `build` already passed
  on that commit and runs them itself otherwise. Versions: `MAJOR.MINOR.PATCH`, each
  below 100. Details: [docs/releasing.md](docs/releasing.md).
- **Style.** Comments and commit messages say *why*, in plain sentences,
  as the existing ones do: a subject that says what changed for the user,
  a body with the reason and what was tried. Keep pure logic (parsers,
  ranking, state) apart from Android calls so it gets a unit test.
- **Docs move with the code.** When a change alters what a doc describes,
  update that doc in the same commit:
  - **README.md:** what the user sees (tabs, pages, settings, how a part behaves).
  - **AGENTS.md:** how it's built, traps, the desktop table.
  - **[docs/claude-bridge.md](docs/claude-bridge.md):** the bridge's routes.
  - **[docs/desktop-parity.md](docs/desktop-parity.md):** a part ported, a
    desktop change carried over, or a new difference found.
  - **[docs/claude-usage-ledger.md](docs/claude-usage-ledger.md):** Claude and
    Copilot usage: what the phone records, sends and shows.
  - **Screenshots under `docs/screenshots`:** when the look changes.

## Seeing a change: pick the quickest way that shows what's needed

Go down the list and stop at the first rung that can answer the question.
Every rung is `scripts/preview.sh <mode>`, or the Gradle line shown.

| # | Rung | Answers | Needs | Time |
|---|------|---------|-------|------|
| 1 | Unit tests: `./gradlew :app:testDebugUnitTest --tests '*.SomeTest'` | logic: rules, parsing, cron, routing, memory, Sága | nothing | ~20–40 s |
| 2 | `scripts/preview.sh shots <screen>` | how a screen looks: layout, colour, text, states | nothing | ~15–18 s one screen, ~30 s all |
| 3 | `scripts/preview.sh phone` | how it behaves on the real phone | the phone connected over adb | ~1–2 min |

**1 · Unit tests.** For anything that isn't pixels. Run only the test
class you touched; run the whole suite once before you finish.

**2 · Screenshots (Robolectric).** Draws the screens on the JVM into
`app/build/screenshots/*.png`, with the fake data `ScreenshotTest` sets up.
Draw only the screen you changed: `shots alerts` (the names are the test
names in `ScreenshotTest`: ask, alerts, messages, phoneTab, jobsTab,
huginnTab, memory, chats, chat, settings, tree, runes, boot,
focusStrip, focusRecap, health, promisesTab, today, performance, code; plus `home`,
`aurora` and `review`, a goal part's branch review). The script prints the PNGs it drew; open them with the Read
tool and look. Use this for any UI change. Most of the time is Robolectric
starting (~10 s); a screen itself takes about 1 s, so draw several in one
run rather than one run each.

If the state you need isn't drawn, add a test to `ScreenshotTest` (one per
screen, using `Shots`: `shot()` waits until the screen has settled, never
sleep a fixed time) rather than going to the phone. Works anywhere,
including cloud sessions.

Shots can't show: Gemma answering, notifications, permissions dialogs,
alarms and WorkManager, the calendar, Mímir sync, real performance or
animation timing.

**3 · The phone.** Only when the answer needs one of the things shots
can't show. `phone` installs Ygg Dev, opens it, and saves a screenshot to
`app/build/preview/phone.png`. Then:

- `scripts/preview.sh phone-shot`: screenshot it as it is now
- `scripts/preview.sh phone-log`: the app's log, for crashes

To get to a screen, tap with `adb shell input tap X Y` (coordinates from
the screenshot, which is the phone's real resolution) and take another
shot. If the script says no phone is connected, don't try to fix it: tell
the user, and fall back to shots where you can.

Screenshots are only taken while Ygg Dev is on screen; the script refuses
otherwise. Don't work around that with a raw `adb exec-out screencap`:
whatever else is on the phone is the user's private business.

The phone is the user's own Pixel. Ygg Dev (`…yggdrasil.debug`) is a
separate app from their release Yggdrasil; never touch the release app
(`io.github.sebbejohansson.yggdrasil`): no uninstall, no clearing data.

### Not for agents

**Live Edit** in Android Studio is how the user tries UI changes by hand:
edits show on the phone in about a second. Agents don't use it. If the
user is iterating on looks with you, suggest it.

### Saying what you checked

When you report a change, say which rung you used. If it needed rung 3
and you couldn't reach the phone, say so; don't present shots as proof
of behaviour they can't show.

## The Claude bridge

```
Ygg ──HTTP 127.0.0.1:8765 (key)──► ygg_bridge.py ──► claude (cloud starts, -p, auth)
                                         │
                                         └──► herdr server per account ──► claude in panes (local sessions)
```

- `app/src/main/assets/bridge/ygg_bridge.py`: one stdlib Python file, the
  contract in [docs/claude-bridge.md](docs/claude-bridge.md). Every call but
  `/health` needs the bridge's key. The Kotlin side is `llm/claude/Bridge.kt`
  (client), `BridgeUi.kt` (settings, cloud popup), `LocalUi.kt` (local
  sessions).
- **Where it runs:** by default in **Ygg's own Linux** (`linux/OwnLinux.kt`):
  Ubuntu 24.04's base, unpacked into app storage, run under proot shipped as
  a native library (`linux/Proot.kt`), kept up by `LinuxBridgeService`.
  `assets/linux/setup.sh` installs packages, Claude Code and herdr (both
  pinned and checksummed). UserLAnd and Termux are alternatives.
- **Accounts:** each Claude account is its own `CLAUDE_CONFIG_DIR`
  (`~/.ygg-bridge/accounts/<id>`); `default` is claude's own `~/.claude`.
  Every claude and herdr run gets its account's environment.
- **Cloud sessions:** `claude --cloud` takes the repo and branch from the
  folder it runs in, so the bridge makes one: a stub first (origin, the
  branch tip's trees, `--depth 1 --filter=blob:none`, a sparse checkout of
  nothing), a full clone if claude refuses the stub. Results are read in
  the Claude app (there's no supported API to read them back).
- **Local sessions:** Claude Code interactive in herdr, in the phone's own
  checkout (`~/.ygg-bridge/work/<owner>/<repo>`, cloned once, never reset).
  Ported from the desktop's own-session path (below).

## Proot: what bit us

Each of these cost a release. Keep them when changing the bridge.

| Trap | Fix |
| --- | --- |
| `--link2symlink` (dpkg needs it) turns hard links into symlinks; `claude --cloud` refuses a tree whose `.git` holds links | git runs with `core.createObject=rename` (bridge's `git()`, and `GIT_CONFIG_*` for claude and herdr); `plain_git_files()` rewrites any link left in `.git` |
| A unix socket path must fit 108 bytes, and proot's counts the host path (`/data/user/0/<pkg>/files/linux/ubuntu/...`) | each account's herdr listens on `/tmp/yh-<hash>.sock` via `HERDR_SOCKET_PATH` |
| Interactive claude stops at the theme picker and "trust this folder?" with nobody to answer | `prepare_claude()` writes `hasCompletedOnboarding` and the folder's trust into the account's `.claude.json` first |
| Claude's installer and auto-updater copy the binary over itself, which fails | `setup.sh` places the binary by hand; `DISABLE_AUTOUPDATER=1` |
| An app update brings a new bridge, but the guest kept the old copy | `LinuxBridgeService` calls `OwnLinux.refreshBridge()` before each start |
| `--kill-on-exit`: when the bridge restarts, herdr and every pane go with it | sessions keep their claude session id; a message to an ended one resumes it (`claude --resume`) |
| Android's per-app memory and CPU leave out child processes (all of Linux) | `core/Procs.kt` reads `/proc` for the app's uid |
| Tests importing the bridge from `assets/` leave `__pycache__` there, which would go into the APK | the bridge test sets `sys.dont_write_bytecode` |

## Desktop and phone: what differs and why

The big differences and their reasons. The full list (what isn't ported,
every behaviour that differs, and desktop changes still to carry over) is
[docs/desktop-parity.md](docs/desktop-parity.md); update it when you port
something or find a new difference.

| Area | Desktop | Phone | Why |
| --- | --- | --- | --- |
| Parts | one process each, HTTP between them | packages in one app | one APK, no server; Android kills stray processes |
| Sindri (agents) | your sessions *and* its own "ask" agents in herdr, auto-allow, races | your sessions only (Sindri's Path A) | the phone starts sessions for you, not agents of its own |
| Session state | transcript (`ReadTranscriptState`), a herdr dialog overrides as blocked | the same algorithm, ported (`transcript_state`, `dialog_of`) | so both show sessions the same way |
| Finding a session's transcript | Claude's `cc-socks` + `sessions/<pid>.json` registry | herdr's `pane.process_info` pids → `sessions/<pid>.json`, the id kept in the session record | no socket dir under proot; the record survives the pane |
| Prompting | once; refused while a dialog shows | the same; an ended session is resumed first | bridge restarts end panes on the phone |
| Choosing in a dialog | only while the same question, key and label show | the same | a digit means something else in the next dialog |
| Resume | `claude --resume <id>` in a new herdr workspace | the same, under a new herdr name | |
| herdr | your own server, default socket | one headless server per account, short socket | accounts; the socket path limit |
| Claude accounts | one | several, by `CLAUDE_CONFIG_DIR` | personal and work on one phone |
| Cloud starts | in your real checkout | in a stub, or a full clone | the phone has no checkout |
| Sága's session list | publishes this machine's sessions to Mímir | reads other devices' and sends them requests; the phone's own sessions are **not published** | not ported yet |
| Reaching a machine | the widget's nodes (`nodes.json`): each part at `https://<tailnet name>:<port>` with that machine's token, read-only from a work machine | `nodes/`: Sindri (sessions, requests), Gjallar (alerts, Seen/Snooze/Mute), Ratatoskr (parts) so far; a machine reached directly replaces its Mímir copies, and what you ask is done at once rather than queued; the mapping to `DeviceSessions` is the desktop Sága's `readSessions` | the phone runs its own Norn, Huginn and Hermóðr; a machine's Norn answers the Ask tab only when chosen, as the dashboard's assistant picker, and the phone's inbox, calendar and messages stay its own |
| Model | the desktop's own | Gemma 4 on the phone (LiteRT-LM); Claude through the bridge if set up | no server to call |
| Watchers | Ratatoskr, Munin, Loki, Heimdall as processes; a part is "down" when its `/health` doesn't answer | the same checks, keys and titles in one process (`core/Watch.kt` is the desktop's watch: 2 fails down, 2 passes up); "down" is what a part can tell itself (the bridge answering); Ratatoskr every 15 min, not 30 s | one process; Android's background limits |
| Ratatoskr's heartbeat | Gjallar raises `silent:ratatoskr` when it stops beating | Ratatoskr's round, late by its own clock, has Gjallar raise it | no separate process to beat |
| Munin offline | raises `offline` | waits, raises nothing | a phone is offline often and on purpose |
| Heimdall | five checks on the machine and repos, nightly | a GitHub Action on the repo into an issue the app reads, plus phone checks | the app ships from the repo; the phone has no repos or ports to scan |
| Loki | switch, proxy and freeze tricks, passive strikes, tales | the switch's health and loop tricks only, manual; during a strike it asks Ratatoskr for a round every 30 s | proxy and freeze need processes; not ported yet: passive strikes, tales |
| Performance | `perf.vue` | Perf steps, plus `/proc` processes, battery, storage, and other apps via Usage access | proot's processes are invisible to Android's per-app numbers |

For parity work, the desktop's sources: `sindri/conduit_claude.go`
(transcripts, state, titles, resume args), `sindri/conduit_herdr.go` (herdr
client, dialogs), `sindri/agent_sessions.go` (session routes),
`saga/sessions.go` (what the phone receives and how requests are carried
out), `sindri/herdr_engine.go` (Sindri's own agents, not ported).

## Don't

- Write a GitHub token into a repo's config: the bridge passes it as a
  header to its own git, and the work checkout's credential helper reads it
  from `~/.ygg-bridge/github` when git asks.
- Add a dependency to the bridge: it is one stdlib Python file the app
  copies into whatever Linux runs it.
- Send what Usage access shows (other apps' use) anywhere: it stays on the
  phone.
- Put model ids in commits, comments or docs.

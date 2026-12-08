# Claude bridge

Ygg's Claude bridge runs the real **Claude Code** CLI on the phone, with
your own Claude subscription, so the app can:

- **start Claude Code cloud sessions** for a repo, with no computer on;
- **send follow-ups** to any of your cloud sessions, including ones the
  desktop started;
- **answer for the Claude provider**, when you allow Claude to answer
  (behind `NameGuard`, see Privacy).

The app never calls Anthropic directly and never holds a Claude token.
Anthropic doesn't allow third-party apps to use claude.ai login or
subscription limits, so the app only talks to the bridge on `127.0.0.1`,
and the bridge runs `claude`.

```
Ygg ──HTTP 127.0.0.1:8765 (key)──► ygg_bridge.py ──► claude --cloud / claude -p
                                   (Ygg's own Linux: Ubuntu under proot)
```

Claude Code supports Ubuntu but not Android itself, so the bridge and
`claude` run in Linux. Three places can host it; Ygg's own Linux is the default.

| Place | What it is | Always on |
| --- | --- | --- |
| **Ygg's own Linux** (default) | Ubuntu 24.04's official base, under proot shipped inside Ygg | Yes: Ygg's own foreground service, starts with the phone |
| UserLAnd | UserLAnd's Ubuntu (Play Store, free), also proot | While its session runs |
| Termux | Termux with Ubuntu (proot-distro) | With Termux:Boot and its wake lock |

All three run the same `ygg_bridge.py` and set up with the same
`app/src/main/assets/linux/setup.sh`. proot shares the phone's network, so
Ygg reaches the bridge on `127.0.0.1` in each.

## Ygg's own Linux (default)

Settings → Claude bridge → *Ygg's own Linux*:

1. **Set up:**
   - Ygg downloads Ubuntu 24.04's base for arm64 (about 30 MB, checked
     against Ubuntu's SHA-256) and unpacks it into its own storage.
   - It then runs `setup.sh` inside it: Python, git, util-linux, and Claude
     Code's official binary from Anthropic's download host, checked against
     its manifest.
   - About 1 GB once done. *Update* runs it again, and *Remove* deletes it
     all.
2. **Sign in to Claude:**
   - Ygg runs `claude auth login` and shows its link. Open it, sign in, and
     paste the code back into Ygg.
   - The bridge's key is in Ygg's own storage, so Ygg takes it by itself.
3. **Always on:**
   - The bridge runs in a foreground service with a quiet notification
     (with *Stop*). It starts again if it stops, and starts with the phone.
   - Allow Ygg in the background (battery: Unrestricted) when asked.
   - If Android still stops it: Developer options → *Disable child process
     restrictions*.

**How it runs:**
- **proot:** Termux's builds of `proot`, its loader, `talloc` and
  `libandroid-shmem` ship as Ygg's native libraries, because Android runs no
  program written into app storage.
- **Updating proot:** `linux/prepare-proot.py` fetches and checks them;
  licences are in `docs/licenses/proot-NOTICE.md`.
- **Claude Code:**
  - It isn't installed with `claude install`, because its self-copy fails
    under proot.
  - Its auto-updater is off (`DISABLE_AUTOUPDATER=1`); *Update* brings the
    newest instead.
- **Tested:** `LinuxIntegrationTest` (run with `YGG_LINUX_IT=1`) does it all
  for real on a desktop Ubuntu with its own proot: unpack, `setup.sh`, Claude
  Code running, and the bridge answering on 127.0.0.1. What it can't cover is
  Android's proot build on the phone.

## UserLAnd or Termux

Settings → Claude bridge → *UserLAnd* or *Termux* → **Copy install
command**:

1. Paste the command there and run it. It carries `ygg_bridge.py`,
   `setup.sh` and the installer, because the repo is private.
2. Run `ygg-bridge login` to sign Claude Code in.
3. Paste `ygg-bridge key` into Ygg.
4. **Private repos:** `ygg-bridge github <token>`.
5. **Day to day:** `ygg-bridge start | stop | status | log`.

## Contract

`GET /health` (no key) returns `200 {ok, bridge, claude, github}` when
`claude` is installed, and `503` when it isn't. The app counts no answer as
"not running".

Everything else is signed with the key, which never goes over the port:

- `X-Ygg-Time`: unix seconds, within 60 s of the bridge's clock.
- `X-Ygg-Nonce`: 16–64 hex characters, used once.
- `Authorization: Ygg-HMAC <hex>`: HMAC-SHA256 with the key over
  `method \n path-with-query \n time \n nonce \n sha256-hex(body)`.

A wrong, old or repeated signature is `401`. `Authorization: Bearer <key>` is
still taken from apps older than bridge 2. `GET /v1/proof?nonce=<hex>` (signed)
answers `{proof}`, HMAC-SHA256 with the key over `bridge \n nonce`: the app
checks it before it hands over a GitHub token, so an app posing as the bridge
on the port never gets one. Errors are `{ "error": "…" }` with a non-2xx code.

| Call | Does | Answers |
| --- | --- | --- |
| `POST /v1/cloud {repo, task, branch?, account?}` | shallow-clones `owner/name` into `~/.ygg-bridge/repos` (or updates it), runs `claude --cloud="<task>"` there under `script` (it wants a terminal), and stops it once it prints the session link | `{id, url, repo, task, at}` |
| `GET /v1/cloud` | the sessions it started, newest first | `{sessions: [...]}` |
| `POST /v1/cloud/{id}/message {text, account?}` | `claude -p --cloud=<id> --output-format json -- "<text>"` (text last, so it is never read as an option): queues it in any of your cloud sessions, as the account that started it (or the one given) | `{ok, id, url}` |
| `GET /v1/accounts` | the Claude accounts and who each is signed in as | `{accounts: [{id, name, signedIn, email, configDir}]}` |
| `POST /v1/accounts {name}` | adds an account; sign it in with `ygg_bridge.py login <id>` (or from the app, in Ygg's own Linux) | `{id, name, ...}` |
| `POST /v1/accounts/{id} {name}` / `POST /v1/accounts/{id}/remove` | renames / forgets an account and its sign-in | |
| `GET /v1/local` | the local sessions: Claude Code on the phone, in herdr | `{sessions: [{name, account, repo, task, at, status, dialog}]}` |
| `POST /v1/local {repo, repos?, task?, account?, branch?}` | clones the repo once into `~/.ygg-bridge/work` (then fetches), makes the session its own worktree from the newest `origin/<branch>` (see below), starts `claude` in a herdr workspace there as the account, and types the task | a session, with `refreshed`: its branch and the commit it started from |
| `GET /v1/local/{name}` | the session with its chat (from Claude's transcript) and, while there's none, its screen | a session with `messages`, `screen` |
| `GET /v1/local/{name}/repo` / `GET …/diff?path=` / `POST …/git {action: pull\|push}` | the checkout's branch, ahead/behind, changed files (+/−) and last commits; one file's diff; a fast-forward pull or a push of its branch, with the bridge's GitHub token | |
| `POST /v1/local/{name}/prompt {text}` / `choose {question, key, label}` / `keys {keys}` / `stop` | types a message; picks a dialog's choice while that dialog still shows; presses esc etc.; closes the workspace (the session stays, ended, with its worktree) | `{ok}` |
| `POST /v1/local/{name}/remove` | an ended session: removes its worktree and its local `ygg/` branch (never the branch on GitHub). 409 while that would lose work: changes not committed, or commits not pushed | `{ok}` |
| `GET /v1/repos` | repos to offer when starting a session, most recently used first: those of your local and cloud sessions, the phone's checkouts, then (with a GitHub token) every repo it can read, from GitHub's `/user/repos`, kept 10 minutes | `{repos: [{repo, at, source, branch}]}` |
| `POST /v1/complete {system, maxOutputTokens, messages, purpose?, session?}` | the messages as one prompt, `claude -p --output-format json` with no tools, in an empty folder; `purpose` and `session` say who asked, for the traces (below) | `{text, usage?, costUsd?, model?}` (below) |
| `GET /v1/usage`, `GET /v1/tools`, `GET /v1/traces`, `GET /v1/traces/{prompt}`, `GET /v1/plan`, `POST /v1/plan`, `POST /v1/ingest`, `POST /v1/attribute` | the traces of every Claude Code session on the phone, as the desktop's Hliðskjálf answers them (`api/hlidskjalf.yaml` there; below) | the same bodies as the desktop's |

**What an answer used.** `/v1/complete` also passes on what claude said
the answer used, when it said it: `usage` with claude's own
`input_tokens` (the uncached input only), `output_tokens`,
`cache_read_input_tokens` and `cache_creation_input_tokens`; `costUsd`, its
`total_cost_usd` (what it would cost on the API); and `model`, the first
model in its `modelUsage`. Each is left out when claude didn't say, and an
app that doesn't read them is no worse off; an older bridge sends `{text}`
only, and the app then records nothing. The app keeps each answer's use in
its usage table and sends it to a paired machine's Sindri (`POST
/v1/usage`), so it counts in that machine's Claude window.

Local sessions run Claude Code interactively in herdr (https://herdr.dev), as
the desktop's Sindri does: one headless `herdr server` per account (its socket at a short
`/tmp/yh-<hash>.sock`: under proot a long path overflows a socket's 108 bytes), started with the account's `CLAUDE_CONFIG_DIR`. herdr says
whether Claude works, waits or shows a dialog, and types for you; what Claude
said is read from its transcript (`sessions/<pid>.json` gives the session id).
Setup installs herdr, pinned and checked against its sums. Each Claude starts with
`--remote-control`, as the desktop's Sindri starts them, so a local session
opens in the Claude app too (`YGG_BRIDGE_REMOTE_CONTROL=0`: off).

**Each session its own worktree**, as the desktop's Sindri gives each
agent one, so two sessions never touch each other's work:

- **Where:** `~/.ygg-bridge/worktrees/<owner>/<repo>/<name>`, on a new
  branch `ygg/<name>`. The shared checkout in `~/.ygg-bridge/work` only
  holds the git data; nothing is checked out or changed there.
- **From the newest commit:** each worktree is made from `origin/<branch>`
  (the repo's default branch when none is asked) right after a fetch, so
  a new session starts on what's on GitHub now.
- **Pull** fast-forwards the session's branch: from its own branch on
  GitHub once pushed, from `origin/<base>` before. When it has commits of
  its own beside new ones there, it says to ask Claude to rebase.
- **Push** puts `ygg/<name>` on GitHub. Ahead/behind count against
  `origin/<base>` until then.
- **Stop** ends Claude and keeps the session, ended, with its worktree:
  resume it, or *Remove* it.
- **Remove:**
  - It deletes the worktree and the local branch.
  - It's refused while that would lose work: changes not committed, or
    commits not pushed.
- **Older sessions:** sessions started before worktrees keep running in
  the shared checkout. Removing one only takes it off the list.

**Several repos in one session**, as a desktop goal spans them, but one
Claude and one conversation rather than an agent per repo:

- **Start:** `repos` lists the others besides `repo`. Each gets its own
  worktree from its newest `origin/<default branch>`, all on the same
  branch `ygg/<name>`.
- **Where Claude works:**
  - It starts in `repo`'s worktree and gets `--add-dir` for the others
    (again on resume).
  - A note in its system prompt lists each repo's folder and asks it to
    commit in each one separately.
- **In Ygg:**
  - The session's Changes has a chip per repo.
  - `GET …/repo?repo=`, `…/diff?…&repo=` and `POST …/git {action, repo}`
    act on the chosen one; without `repo`, the first.
- **Remove:**
  - It's refused while any of the repos would lose work, and the error
    names the repo.
  - Otherwise it removes every worktree.
- **If Claude doesn't start:** none of the worktrees are kept.

Accounts: each Claude account has its own claude config folder
(`CLAUDE_CONFIG_DIR`, in `~/.ygg-bridge/accounts/<id>`), so a personal and a
work account each keep their own sign-in. `default` is claude's own
(`~/.claude`). Results stay in Claude: Ygg opens a session there.

The New session forms pick repos as desktop Yggdrasil's ProjectPicker
does: a dropdown of every repo `/v1/repos` gives, picked ones first, with a
search box (a whole `owner/repo` nobody knows yet is offered too). A local
session takes up to six; the first is where Claude starts.

`claude --cloud` clones the GitHub remote at the checkout's branch, so the
bridge needs only a shallow checkout, and the Claude GitHub App must be on
the repo. Anthropic has no API to list cloud sessions, so the bridge lists
the ones it started. The desktop's appear through Mímir.

## Traces (Hliðskjálf)

The bridge keeps what the desktop's Hliðskjálf keeps, for every Claude Code
session on the phone (the Code tab's local sessions, the provider's
`/v1/complete` answers, and anything you run by hand), in
`~/.ygg-bridge/hlidskjalf.db` (mode 600), with the desktop's tables:

- **sessions:** project, folder, branch, Claude Code's version, how it was started, title, first and last activity
- **prompts:** what you typed (the first 20 000 bytes)
- **calls:** each API call's model, tokens (input, output, cache read, cache write 5 min and 1 h, thinking), web searches and fetches, service tier, speed and stop reason
- **tools:** each tool call's name, input (20 000 bytes), start, end, time taken, whether it failed with the error (2 000 bytes), and the result's size (not the result)
- **plan:** the plan's 5-hour, 7-day and spend shares, when they changed
- **attributions:** who asked for a session: `phone:code` (a Code tab session, its name as the agent), `app:<purpose>` (a `/v1/complete` answer, the Ask chat as the agent), or what `POST /v1/attribute` says; a session nobody claims is yours
- **files:** how far each transcript was read

It reads every account's `projects/` folder (subagents included) every
minute (`YGG_BRIDGE_TRACE_EVERY`, seconds) from where it stopped, and at once
when a session's hooks ask. A transcript Claude Code cleans up after 30 days
stays here; nothing is deleted, as on the desktop. Nothing here leaves the
phone unless the app asks for it.

Each Claude the bridge starts gets `--settings` with a status line
(`ygg_bridge.py statusline`: the model, context and plan shares, which it
stores, as the desktop's `ygg statusline`) and Stop, SubagentStop and
SessionEnd hooks (`ygg_bridge.py ingest`). Neither ever fails. In those
sessions this status line replaces your own. `YGG_BRIDGE_TRACES=0` turns all
of this off. A Python without `sqlite3` keeps no traces and the routes answer
503; the rest of the bridge works.

Checked against the desktop: the same transcripts ingested by Hliðskjálf's Go
and by the bridge give the same rows in every table and the same JSON from
the routes.

`bridge/test_ygg_bridge.py` tests all of this over HTTP with a fake
`claude` and a local git repo, and runs in CI. `BridgeContractTest` runs the
app's client against the real bridge.

## Privacy

What you send to a cloud session goes to Anthropic, as in the Claude app.
For the Claude *provider* (Ygg's own questions), the router only sends
requests marked `Privacy.MAY_LEAVE_DEVICE`, and the bridge sits behind
`NameGuard`. It works like Yggdrasil's Norn, ported from `internal/pseudo`
with its tests:

- **Swapping:** people's names and email addresses become placeholders
  (Person 1, Person 2…) before anything goes, and the answer gets the names
  back.
- **Finding names:** from People who matter, the names the local model
  (Gemma, on the phone) finds in pieces of up to 4,000 characters, and the
  shape of an email address.
- **Legend:** what a placeholder is (e.g. "someone who matters to the user")
  is told to Claude beside it.
- **If unsure, nothing is sent:** when the local model can't look for names,
  or a known name is still there after the swap.
- **Turning it off for a while:** *Send names 2 h*, next to the Claude
  switch, sends names as they are for up to two hours. *Swap again* ends it.

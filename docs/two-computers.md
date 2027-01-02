# Working from two computers

Code goes through git. Everything git ignores but development needs goes through `sync/`, a folder at the repo root that a file-sync tool keeps the same on both computers. `sync/` is never committed.

## Before switching computers
Commit and push on the one you leave, then `git pull` on the other. Put any new local-only file in `sync/`.

## Where things are
| In `sync/` | What it is | Where it goes |
|---|---|---|
| `keys/debug.keystore` | Android debug signing key. Both computers must use this one, or installs over the existing app and Google sign-in fail. | `~/.android/debug.keystore` (keep a copy of any key already there) |
| `local-config/google-services.json` | Firebase client config | `app/` |
| `local-config/.mcp.json`, `codex-critique.md` | Local tool config and review notes | repo root, if wanted |
| `accuracy-run/` | Test, dev and train sets, scripts, harness sources, `requirements.txt`. Edit these here, not in temp folders. | used in place |
| `stayaccountable-2-models.zip` | Model checkpoints, unshipped exports, picture models | unzip outside `sync/` |

## Set up once on each computer
Tools are listed in [development.md](development.md). Then:

- `local.properties` with `sdk.dir` pointing at that computer's Android SDK (Android Studio writes it; not synced)
- `npm install` in `backend/` and `backend/worker/`
- the Python packages in `sync/accuracy-run/requirements.txt`, for accuracy work only

Deploy credentials are not in `sync/`. They live in `~/.secrets/stayaccountable/` on both computers, shared directly between them. Never copy them into the repo.

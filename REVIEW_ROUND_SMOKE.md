# Live smoke runbook — automatic next review round (PR #115)

`render-review-round-smoke.ps1` verifies, against the deployed API, that accepting an improved
version starts a fresh review round in the same call. Use it after the Render deploy of PR #115
(merge commit `43197ae`).

## What it proves

For one prepared brief, the script asserts:

**Before the accept (read-only)**
- the case is readable and in `RESUBMITTED`;
- a round is configured, and its mode / `reviewsNeeded` / `dueDate` are captured;
- an answered improvement request with a stored revision exists.

**The accept**
- `POST /cases/{id}/revisions/{revisionId}/accept` returns `200` with `briefStage = IN_REVIEW`;
- the response field names are unchanged (`briefId`, `revisionId`, `versionNumber`, `briefStage`,
  `acceptedBy`, `acceptedAt`).

**After the accept (read-only)**
- quorum is on round N+1 with the same `required`, `completed = 0`, `met = false`;
- the reviewers panel is on round N+1 with copied `mode` / `reviewsNeeded` / `dueDate` and an
  **empty** reviewer list;
- round N is still readable via `GET /cases/{id}/reviews?round=N`;
- a `submission.review_round_started` audit entry exists for the brief (admin credentials needed).

The single state-changing call is the accept. Run `-DryRun` first to check the brief without
mutating anything.

## Prerequisites

1. **PR #115 is deployed to Render.** The script itself is the deployment check: if the quorum
   stays on round N after a successful accept, the old build is still live.
2. **One prepared brief.** It must be `RESUBMITTED` with an answered improvement request and
   round-1 review settings. In the coordinator UI this is a brief where changes were requested
   and the submitter has already sent the improved version, but it has **not** been accepted yet.
   The `-DryRun` run confirms all of this.
3. **Credentials in environment variables only** (never in the script, a file, or chat):

   | Variable | Used for |
   |---|---|
   | `UNIPOD_COORDINATOR_EMAIL` / `UNIPOD_COORDINATOR_PASSWORD` | required; login and all reads/accept |
   | `UNIPOD_ADMIN_EMAIL` / `UNIPOD_ADMIN_PASSWORD` | optional; audit-log assertion only |

## Run

From PowerShell in the repo root:

```powershell
$env:UNIPOD_COORDINATOR_EMAIL = 'coordinator@example.org'
$env:UNIPOD_COORDINATOR_PASSWORD = [System.Net.NetworkCredential]::new(
    '', (Read-Host -AsSecureString 'Coordinator password')).Password
# Optional, for the audit-log check:
$env:UNIPOD_ADMIN_EMAIL = 'admin@example.org'
$env:UNIPOD_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new(
    '', (Read-Host -AsSecureString 'Admin password')).Password

# 1. Check the brief is suitable — no writes.
.\render-review-round-smoke.ps1 -BriefId '<brief-uuid>' -DryRun

# 2. Run the real smoke test; type ACCEPT at the confirmation prompt.
.\render-review-round-smoke.ps1 -BriefId '<brief-uuid>'

# 3. Clear the secrets from the shell when done.
Remove-Item Env:UNIPOD_COORDINATOR_EMAIL, Env:UNIPOD_COORDINATOR_PASSWORD,
             Env:UNIPOD_ADMIN_EMAIL, Env:UNIPOD_ADMIN_PASSWORD -ErrorAction SilentlyContinue
```

Use `-SkipAuditCheck` if no administrator account is available (that assertion is skipped, the
rest still runs). Use `-BaseUrl http://localhost:8080/api` to point at a local backend instead.
`-Force` skips the confirmation and is intended only for automation. Exit code `0` means every
executed check passed; `1` means at least one failed; `2` means you declined the confirmation.

## Troubleshooting

| Symptom | Meaning / action |
|---|---|
| `Cannot read the brief` | Wrong UUID, or the brief is not visible to that coordinator account. |
| `Brief is RESUBMITTED` fails | The brief was already accepted — the accept is one-shot. Pick another prepared brief. |
| `No revision exists` | The submitter has not answered the change request yet. |
| `Accept returns 409` | The case version changed between the read and the accept. Re-run from the start. |
| `Quorum advanced to the next round` fails, round still N | **#115 is not deployed yet** (or the deploy did not complete). Trigger the Render deploy and retry with a fresh prepared brief. |
| `Mode / reviewsNeeded / dueDate were copied` fails | Unexpected settings propagation — investigate before merging any further review work. |
| `Reviewer panel is empty` fails | Reviewers carried over; this is the bug #115 was meant to close. |
| `Round-start audit entry was written` fails | The accept succeeded but the audit side effect did not; check the API logs. |
| DNS / timeout errors | The host is unreachable from this machine. Use `-BaseUrl` against a reachable deployment. |

## Scope and exclusions

- The script seeds nothing and creates no accounts. It consumes one prepared brief; that brief is
  left in `IN_REVIEW` with a new empty round after the run.
- It does not test the manual `POST /cases/{id}/review-rounds` endpoint (unchanged by #115), the
  frontend, or the deferred Render/Vercel redeploys.
- No credentials, tokens or personal data are written to disk or printed by the script.

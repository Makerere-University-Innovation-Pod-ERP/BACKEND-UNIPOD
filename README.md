


# BACKEND-UNIPOD

Backend API for the Makerere Innovation Hub ERP, built to manage core department workflows.

## Backend package layout

Java sources use the existing `org.unipod.unipoderpbackend` base package and
group feature-specific classes inside each application layer:

* `controller.submission`, `service.submission`, `model.submission`,
  `repository.submission`, and `dto.submission` — submission workflow.
* `controller.reception` and `dto.reception` — reception queue.
* `controller.dashboard`, `service.dashboard`, `repository.dashboard`, and
  `dto.dashboard` — manager overview dashboard.
* `controller.sector`, `dto.sector`, `model.sector`, `repository.sector`, and
  `service.sector` — sector catalog and membership.
* `exception.submission`, `exception.sector`, and `exception.storage` contain
  domain-specific errors; `exception` contains shared API error handling.
* `service.storage` and `config.storage` — document storage integrations.
* `model.submission.CaseStage` — the seven W4 case-file stepper stages.
* `config`, `security`, and `util` — application-wide configuration, security,
  and reusable helpers.
* Shared types, such as pagination responses, remain directly in `dto`.

The Spring Boot application class stays at the base package so component and
entity scanning cover each layer.

`config.ClockConfiguration` provides a shared system `Clock` configured for
`Africa/Kampala`, keeping production timestamps timezone-consistent. Tests can
inject a fixed clock when deterministic timestamps are required.

## Waluube Case Workflow

The Waluube API contract is documented in [`openapi.yaml`](./openapi.yaml).

### Submission Creation and Registration

* `POST /api/submissions` creates a draft and atomically assigns its immutable `BRF-{year}-{sequence}` tracking reference.
* Submitters may create submissions for themselves. Their identity comes from the authenticated principal, not the request body. Intake staff may create a walk-in submission for a separate submitter.
* `PUT /api/submissions/{id}` updates a draft. Only the submitter who owns the draft may change its content; intake staff must comment or request information instead and receive `403` if they attempt an edit.
* `POST /api/submissions/{id}/submit` submits a completed draft for reception review and publishes `submission.submitted` notifications to the submitter and, when configured, to the reception mailbox.
* `POST /api/submissions/{id}/reply` lets the owning submitter answer an information request while the brief is `SUBMITTED` or `AWAITING_INFORMATION`, or provide an improved version while it is `IMPROVEMENT_REQUESTED`. Open requests are resolved automatically; the brief returns to `SUBMITTED` or moves to `RESUBMITTED`.
* `POST /api/submissions/{id}/register` records receipt in the legacy/assisted flow and adds the stage-history entry while preserving the original tracking reference.
* `POST /api/submissions/{id}/forward` can register and forward a draft to a department in one transaction, or forward a submitted brief. It accepts an optional handover `note`; every forward path requires a complete reception checklist.
* `POST /api/submissions/{id}/confirm-project` closes intake by confirming the brief as a project. An optional `projectCode` is accepted; otherwise a category-prefixed `{STU|GEN|SRV}-{year}-{sequence}` project code is allocated from a project-only sequence.
* `POST /api/submissions/{id}/reject` closes intake as `CLOSED` with a required `reason` and notifies the submitter.
* Intake staff can use `POST /api/submissions/{id}/request-information` to attach a reason, a note, or a list of missing items to a brief and enqueue a notification. Updating a draft clears the outstanding request.
* `GET|PUT /api/submissions/{id}/reception-checklist` records the four canonical reception verification lines, with an optional note per line. The checklist can be changed while the submission is `DRAFT` or `SUBMITTED`, and must be complete before the submission is forwarded.
* `GET|POST /api/submissions/{id}/missing-items` lists outstanding and resolved requests and records both information and document requests. `POST /api/submissions/{id}/missing-documents` remains the strict document-only form.
* `POST /api/submissions/{id}/reminders` marks open missing items as reminded and enqueues a reminder notification. `POST /api/submissions/{id}/missing-items/{itemId}/resolve` closes an item manually; uploading a matching document closes it automatically.
* `POST /api/submissions/assisted` captures a walk-in brief and creates a minimal `SUBMITTER` account. The one-time temporary password is returned once, and the login response flags that the submitter should change it. A single-use `setPasswordToken`/`setPasswordUrl` lets the submitter choose a password through `POST /api/auth/set-password` instead.

Tracking and project references use different formats:

* Tracking references: `BRF-{year}-{sequence}` for every submission category.
* Student projects: `STU-{year}-{sequence}`.
* General-public projects: `GEN-{year}-{sequence}`.
* Service-request projects: `SRV-{year}-{sequence}`.

Tracking references and project references use separate yearly sequences. Sequence allocation is transactional and safe for concurrent submissions sharing a category and year.

Three brief categories are supported: `student`, `general`, and `service_request`. Student drafts may be saved before all student details are available. However, submitting or registering requires:

* Student number.
* Programme.
* Supervisor.
* Recommendation-letter status.

Service requests require `serviceRequested`, `expectedResult`, and a preferred `preferredAt` date and time at register/submit time. Every brief requires `acceptedRulesVersion` before it can be registered or submitted. A blank `department` defaults to `Innovation` for general and student briefs and is suggested from the active sector names for service requests. General-public submissions must not contain student-only or service-only details.

### Submission Lifecycle

The canonical lifecycle has fourteen statuses:

`DRAFT`, `SUBMITTED`, `AWAITING_INFORMATION`, `FORWARDED`, `IN_FACT_FINDING`, `READY_FOR_REVIEW`, `IN_REVIEW`, `IMPROVEMENT_REQUESTED`, `RESUBMITTED`, `CONFIRMED_AS_PROJECT`, `AWAITING_PAYMENT`, `IN_PROGRESS`, `COMPLETED`, and `CLOSED`.

The normal path through the lifecycle is:

1. `DRAFT` → `SUBMITTED`
2. `SUBMITTED` → `AWAITING_INFORMATION` → `SUBMITTED`, or `SUBMITTED` → `FORWARDED`, `CONFIRMED_AS_PROJECT`, or `CLOSED`
3. `FORWARDED` → `IN_FACT_FINDING` or `READY_FOR_REVIEW`
4. `IN_FACT_FINDING` → `READY_FOR_REVIEW`, `IN_REVIEW`, or `IMPROVEMENT_REQUESTED`
5. `READY_FOR_REVIEW` → `IN_REVIEW`, `IMPROVEMENT_REQUESTED`, or `CLOSED`
6. `IN_REVIEW` → `IMPROVEMENT_REQUESTED`, `CONFIRMED_AS_PROJECT`, `AWAITING_PAYMENT`, or `CLOSED`
7. `IMPROVEMENT_REQUESTED` → `RESUBMITTED` → `IN_REVIEW`
8. `CONFIRMED_AS_PROJECT` → `AWAITING_PAYMENT` or `IN_PROGRESS`
9. `AWAITING_PAYMENT` → `IN_PROGRESS`
10. `IN_PROGRESS` → `COMPLETED` or `CLOSED`

`REJECTED` is retired; rejection now records the reason and moves the brief to `CLOSED`. `RECEIVED` and `REGISTERED` are retired and are no longer valid API statuses. The API rejects skipped, backward, and role-invalid transitions.

Forwarding a case:

1. Requires a complete reception checklist for every forward path.
2. For a draft, validates required student/service evidence and accepted rules, then registers it and moves it to `SUBMITTED`.
3. Assigns an active sector from the catalog and records the optional handover note.
4. Records each stage-history change.
5. Inserts a `submission.forwarded` record, including the sector's notification
   address, into `notification_outbox`, plus a `submission.forwarded_copy`
   notification to the submitter.

These operations happen within the same database transaction.

**Notification delivery:** When email delivery is enabled, a scheduled worker
claims outbox events with database leases and `SKIP LOCKED`, sends them through
SMTP, and retries failures with capped exponential backoff. Delivery is
at-least-once: an interruption after SMTP accepts a message but before the
database records success can cause a duplicate. With delivery disabled, events
remain in the outbox for an external consumer.

Delivery attempts are capped at ten. Events that continue to fail are moved to
the dead-letter state for operator review. V6 retires pre-existing forwarded
events that lack the sector recipient fields required by the SMTP worker,
rather than retrying them indefinitely.

Information requests are stored on the brief and written to the same outbox.
Submitter-facing events include `submission.submitted`, `submission.reply_received`,
`submission.confirmed_as_project`, `submission.rejected`, and
`submission.forwarded_copy`. Waluube HTTP requests, including denied requests,
are recorded in `audit_events`.

### Browser Push Notifications

Browser push is opt-in and complements the authenticated in-app notification
feed. It requires the backend environment variables `VAPID_PUBLIC_KEY`,
`VAPID_PRIVATE_KEY`, and `VAPID_SUBJECT`; keep the private key in deployment
secrets and never commit it. Generate a key pair with
`npx web-push generate-vapid-keys --json`. Use the same key pair for the lifetime
of the application, and set the subject to a contact URI such as
`mailto:admin@example.org`. The frontend must be served over HTTPS (localhost is
also supported by browsers). Without these variables the in-app feed continues
to work and the push configuration endpoint reports push as disabled.

The browser registers its service worker only after the user enables push.
Subscriptions are owned by the authenticated account, and the backend removes
expired endpoints when a push provider returns `404` or `410`.

### Reception Queue

Reception staff can use:

`GET /api/queues/reception`

This endpoint returns paginated submitted briefs and queue counters:

* `inQueueCount`: Number of `SUBMITTED` briefs waiting for reception review.
* `awaitingActionCount`: Number of briefs with missing information or documents (awaiting a submitter reply or with open missing items).
* `recentlyUpdatedCount`: Number of visible cases updated within the last 14 days.

Drafts are private to their owner and do not appear in the queue. The list is ordered by submission date, newest first.

### Submission Endpoints

| Method | Endpoint                           | Description                                             |
| ------ | ---------------------------------- | ------------------------------------------------------- |
| GET    | `/api/submissions`                 | Lists all submissions.                                  |
| GET    | `/api/submissions/search`           | Reference, title, or submitter-name search.             |
| GET    | `/api/submissions/mine`            | Lists submissions registered by the authenticated user. |
| GET    | `/api/me/submissions`               | Lists the signed-in submitter's submissions, optionally filtered by `tab=BRIEFS` or `tab=SERVICE_REQUESTS`, with any waiting-for-you action. |
| GET    | `/api/me/submissions/{id}`          | Returns one submitter-owned case with its waiting-for-you action. |
| GET    | `/api/me/capabilities`               | Returns the submitter's actions and tab/module availability. |
| GET    | `/api/me/invoices`                   | Lists the signed-in submitter's invoices.               |
| GET    | `/api/me/invoices/{id}`              | Returns one owned invoice.                              |
| POST   | `/api/me/invoices/{id}/proof`        | Uploads payment proof (`reference`, `amount`, `paidOn`, `file`). |
| GET    | `/api/me/invoices/{id}/receipt`      | Returns receipt metadata for an owned invoice.          |
| POST   | `/api/invoices`                      | Creates an invoice as finance staff.                    |
| GET    | `/api/invoices`                      | Lists invoices as finance staff, optionally by `status`. |
| POST   | `/api/invoices/{id}/verify`          | Verifies payment proof (`proofId` query parameter).     |
| POST   | `/api/invoices/{id}/reject`          | Rejects payment proof (`reason` and `proofId` in body). |
| POST   | `/api/invoices/{id}/receipt`         | Issues a receipt after payment is verified.             |
| GET    | `/api/finance/summary`               | Returns invoice and income totals.                      |
| GET    | `/api/facilities`                    | Lists facilities.                                       |
| POST   | `/api/facilities`                    | Creates a facility.                                     |
| PATCH  | `/api/facilities/{id}/status`        | Changes a facility's status.                            |
| PATCH  | `/api/facilities/{id}/safety-pass`   | Configures whether bookings require a safety pass.     |
| GET    | `/api/me/bookings`                   | Lists the signed-in submitter's bookings.               |
| POST   | `/api/me/bookings`                   | Requests a facility booking.                            |
| POST   | `/api/me/bookings/{id}/cancel`       | Cancels an owned booking.                               |
| GET    | `/api/bookings`                      | Lists bookings for staff, optionally by status or date. |
| POST   | `/api/bookings/{id}/approve`         | Approves a pending booking.                             |
| GET    | `/api/sectors/filter-options`        | Returns sector IDs and names to authorized submission readers. |
| GET    | `/api/submissions/{id}`            | Returns a submission, documents, and stage history.     |
| POST   | `/api/submissions`                 | Creates a draft and assigns its tracking reference.     |
| PUT    | `/api/submissions/{id}`            | Updates an owned draft and clears an information request. |
| POST   | `/api/submissions/{id}/submit`      | Submits a completed draft for reception review.         |
| POST   | `/api/submissions/{id}/reply`       | Replies to an information request as the owning submitter. |
| POST   | `/api/submissions/{id}/register`   | Registers a draft in the legacy flow without changing its tracking reference. |
| POST   | `/api/submissions/{id}/request-information` | Requests missing information and enqueues a notification. |
| POST   | `/api/submissions/{id}/forward`    | Registers or forwards a submission to a sector with an optional note. |
| POST   | `/api/submissions/{id}/confirm-project` | Confirms the brief as a project and assigns a project code. |
| POST   | `/api/submissions/{id}/reject`     | Rejects the brief with a reason and notifies the submitter. |
| POST   | `/api/submissions/{id}/transition` | Advances a submission to the next lifecycle stage.      |
| POST   | `/api/submissions/{id}/documents`  | Adds typed document metadata.                           |
| POST   | `/api/submissions/assisted`         | Creates a walk-in draft and a minimal submitter account. |
| GET    | `/api/submissions/{id}/reception-checklist` | Returns the reception verification checklist.   |
| PUT    | `/api/submissions/{id}/reception-checklist` | Ticks checklist lines with a note per line.      |
| GET    | `/api/submissions/{id}/missing-items` | Lists missing information and document requests.    |
| POST   | `/api/submissions/{id}/missing-items` | Records missing information and/or documents.       |
| POST   | `/api/submissions/{id}/missing-documents` | Records documents the submitter still owes.      |
| POST   | `/api/submissions/{id}/missing-items/{itemId}/resolve` | Resolves a missing item.            |
| POST   | `/api/submissions/{id}/reminders`   | Sends the submitter a reminder about open items.        |
| POST   | `/api/auth/change-password`         | Changes the authenticated account's password.           |
| POST   | `/api/auth/set-password`            | Sets a password using a one-time setup token.           |
| GET    | `/api/queues/reception`            | Returns the reception queue and counters.               |
| GET    | `/api/dashboard/overview`          | Returns the manager overview dashboard.                 |

### W4 Case File

The case-file endpoints provide the aggregate, nine-stage stepper, outcome,
document status controls, and per-control capability reasons:

| Method | Endpoint | Purpose |
| ------ | -------- | ------- |
| GET | `/api/cases/{id}` | Returns the case aggregate, stage history, stepper, outcome, review panel, activity, and capabilities. |
| GET | `/api/cases/{id}/capabilities` | Returns `enabled` and `reason` for each mutating control. |
| GET | `/api/cases/{id}/transitions/allowed` | Returns valid next stages for the current actor. |
| POST | `/api/cases/{id}/transitions` | Moves to `to_stage`, recording an optional note. Requires the current `version`. |
| PUT | `/api/cases/{id}/outcome` | Saves a decision (`Confirmed as project`, `Needs more improvement`, or `Closed with a reason`) and note. Requires the current `version` and reviewer quorum. |
| PATCH | `/api/cases/{id}/documents/{docId}` | Updates document status. Requires the current case `version`. |

The nine stepper stages are `SUBMITTED`, `FORWARDED`, `IN_FACT_FINDING`,
`READY_FOR_REVIEW`, `IN_REVIEW`, `IMPROVEMENT_REQUESTED`,
`CONFIRMED_AS_PROJECT`, `IN_PROGRESS`, and `COMPLETED`. `AWAITING_INFORMATION`
maps to the `SUBMITTED` step, `RESUBMITTED` to `IN_REVIEW`, `AWAITING_PAYMENT` to
`CONFIRMED_AS_PROJECT`, and `CLOSED` to `COMPLETED`; `DRAFT` has no stepper step.

Administrators and Innovation Coordinators may perform the canonical transitions.
A Fact-Finding Officer may move a `FORWARDED` or `IN_FACT_FINDING` case to
`READY_FOR_REVIEW` or `IMPROVEMENT_REQUESTED`. Completing fact-finding moves the
case to `READY_FOR_REVIEW`, and saving review settings or assigning a reviewer
advances `READY_FOR_REVIEW` to `IN_REVIEW`.

Administrators and Innovation Coordinators may update outcomes and document
statuses. Other permitted case-file readers receive disabled mutation
capabilities with a reason. Every write includes the current case version;
stale versions return `409 Conflict`. Outcome writes return `409 Conflict`
with `Save stays disabled until the configured reviewer quorum is met` unless
the reviewer-quorum provider is available and reports quorum met.

The case-file review panel is backed by the internal review settings and
assignments, and the case-file activity feed is backed by the audit trail, so
both report `AVAILABLE` by default. A Mark reviewer-team/quorum or David activity
integration can replace the default `CaseFileEnrichmentProvider` bean when those
service contracts are configured. Outcome saving remains disabled until the
reviewer quorum is configured and met.

`/api/submissions`, `/api/submissions/search`, and `/api/submissions/mine` are
paginated. The search endpoint accepts `code`, `page`, and `size`; `page` is
zero-based, defaults to `0`, and `size` defaults to `25` with a maximum of
`100`.

Pagination defaults:

* Default page size: 25.
* Maximum page size: 100.

`GET /api/submissions/mine` filters submissions using the authenticated user's `registeredBy` identity.

### All Submissions and Global Search

`GET /api/submissions` supports the optional `category` (`student`, `general`, or `service_request`), `stage` (status), `sector` (department), `receivedFrom`, `receivedTo` (inclusive received-date bounds in Africa/Kampala), and `q` filters. Results are ordered by received date descending, with the submission ID as a deterministic tie-breaker, and use the same page-size limits as the other submission lists.

`GET /api/submissions/search?code=...` first checks for an exact visible
tracking reference or project code. If neither matches exactly, it searches
visible tracking references, project codes, titles, and submitter names using
a case-insensitive substring match.

The `code` value must not be blank. Literal `%`, `_`, and `\` characters in
substring searches are treated as ordinary text, not wildcard operators.
`receivedFrom` must not be after `receivedTo`.

Visibility is enforced in the database query:

* Drafts are private to their owner (`registeredBy` or `submitterId`).
* Submitters see submissions linked to their submitter identity.
* Reviewers see submissions assigned to their subject.
* Sector Officers see submissions routed to sectors where they are members.
* Administrators, Coordinators, Receptionists, Fact-Finding Officers, and
  Observers see all non-draft submissions.

Student Projects, General Innovations, and Service Requests use the same list endpoint with the appropriate `category` filter. Administrator-only endpoints manage reviewer assignments and Sector Officer membership.

### Dashboard Overview

`GET /api/dashboard/overview`

The M1 manager overview is available only to Administrators and Innovation
Coordinators. It reports across all non-draft briefs and is cached for 30 seconds:

* **Total non-draft briefs**, **waiting for review** (`READY_FOR_REVIEW` and `IN_REVIEW`),
  **needing improvement** (`IMPROVEMENT_REQUESTED`), and **completed this month**.
* **Pipeline**: six grouped lifecycle counts.
* **Needs attention**: up to five open cases that have not changed for more than
  14 days.
* **Overdue equipment returns** from the Fidel integration and **recent activity**
  from the David audit integration.

The Fidel equipment-returns and David audit modules are not connected in this
backend. Their tiles return `NOT_CONFIGURED` with empty metric values until
provider contracts and endpoints are configured; no external values are
fabricated.

The six pipeline groups are:

* **Intake**: `SUBMITTED` and `AWAITING_INFORMATION`.
* **Fact-Finding**: `FORWARDED` and `IN_FACT_FINDING`.
* **Under Review**: `READY_FOR_REVIEW` and `IN_REVIEW`.
* **Refinement Requested**: `IMPROVEMENT_REQUESTED`.
* **Further Handling**: `CONFIRMED_AS_PROJECT`, `AWAITING_PAYMENT`, and `IN_PROGRESS`.
* **Completed**: `COMPLETED`.

### Forwarding a Submission

After registration, forward a case using:

`POST /api/submissions/{id}/forward`

Request body:

```json
{
  "sectorId": "<sector-uuid>",
  "note": "Please assess prototyping support"
}
```

The optional `note` is recorded on the brief, in the stage history, and in the
submitter's forwarded-copy notification.

A `DRAFT` is registered and forwarded in one transaction. Every forward path,
including forwarding a `DRAFT`, requires a complete reception checklist and
returns `409` when a required line is still unchecked.

Create and manage sectors through the sector catalog. Only active sector IDs are
accepted for forwarding; each sector has a notification email address.

| Method | Endpoint | Description |
| ------ | -------- | ----------- |
| GET | `/api/sectors` | Lists active sectors for intake roles. |
| GET | `/api/sectors/filter-options` | Lists only sector IDs and names for submission-list filters, available to submission readers. |
| GET | `/api/sectors/catalog` | Lists all sectors, including inactive ones (Administrator only). |
| POST | `/api/sectors` | Creates a sector (Administrator only). |
| PUT | `/api/sectors/{id}` | Updates or deactivates a sector (Administrator only). The request must include the current `version`; stale updates return `409 Conflict`. |

Forwarding writes an email notification to the outbox in the same transaction
as the stage change. Notification delivery itself is asynchronous.

### Transitioning a Submission

Advance a submission through its lifecycle using:

`POST /api/submissions/{id}/transition`

Example request body for moving to `IN_PROGRESS`:

```json
{
  "stage": "IN_PROGRESS"
}
```

To complete the submission:

```json
{
  "stage": "COMPLETED"
}
```

Transitions must follow the defined lifecycle order.

### Adding Document Metadata

Use:

`POST /api/submissions/{id}/documents`

Example request body:

```json
{
  "name": "Project brief",
  "status": "SUBMITTED",
  "fileReference": "storage_object_01J..."
}
```

The `fileReference` field may be omitted when no file has been attached yet.
An optional `version` may be supplied; when omitted the server assigns the next
per-document-type version, starting at `1`.

Supported document statuses:

* Intake: `REQUIRED`, `OPTIONAL`, `MISSING`
* Case-file review: `VERIFIED`, `SUBMITTED`, `ONE_FILE`, `NOT_REQUIRED`

The file reference must be a provider-generated URL-safe identifier.

The following values are not accepted as file references:

* URLs.
* Filesystem paths.
* File bytes.
* Access tokens.

Files are uploaded with
`POST /api/submissions/{id}/documents/upload` as `multipart/form-data` fields
`name`, `status`, `documentType`, and `file`. The opaque `fileReference` is
generated by the backend. Files are limited to 15 MB (15,728,640 bytes);
oversized requests return `413`. Accepted content types are PDF, Word, Excel,
PowerPoint, RTF, ZIP, plain text, CSV, JPEG, PNG, GIF, WebP, or TIFF images,
and the design formats DXF, DWG, STL, and SVG. When a browser reports
`application/octet-stream`, an allowed file extension is accepted. Anything
else returns `400`. Submitters may upload only while their brief is
`DRAFT`, `SUBMITTED`, `AWAITING_INFORMATION`, or `IMPROVEMENT_REQUESTED`.
Download with
`GET /api/submissions/{id}/documents/{documentId}/file`; responses use the
sanitized original filename when available, are forced to
attachment/octet-stream, and include `nosniff`.

When `S3_STORAGE_ENABLED=true` the bytes go to the configured S3-compatible
bucket. Otherwise (the default) they are stored in Postgres in the
`document_blobs` table, so no external storage account is required. Both modes
expose the same endpoints and reference format.

### Reception Checklist, Missing Items, and Reminders

Reception verifies a submitted brief with:

`GET /api/submissions/{id}/reception-checklist`

`PUT /api/submissions/{id}/reception-checklist`

Every brief uses the same four canonical lines. Each line has a stable `key`, a
human-readable `label`, and an optional `note`. The checklist can be updated
while the submission is `DRAFT` or `SUBMITTED`. Every forward path
requires every line to be checked.

| Key | Verifies |
| --- | -------- |
| `DETAILS_COMPLETE` | The submitter's details are complete. |
| `DOCUMENTS_COMPLETE` | Documents are complete for the brief's type. |
| `FILES_READABLE` | Every attached file can be opened. |
| `CORRECT_TYPE` | Every document is the correct type. |

```json
{
  "items": [
    {
      "key": "DETAILS_COMPLETE",
      "checked": true,
      "note": "Student ID sighted"
    },
    {
      "key": "DOCUMENTS_COMPLETE",
      "checked": false,
      "note": "Project brief still missing"
    }
  ]
}
```

`POST /api/submissions/{id}/request-information` accepts a `reason`, a single
`note`, an `items` array, or any combination. Each item becomes an open missing
item. A `documentType` on an item records a document request; without one it is
an information request. Each item may also carry a `reason`, a `dueAt` deadline,
and a submitter-facing `message`.

Missing items and reminders use:

* `POST /api/submissions/{id}/missing-items` — records information and/or document requests.
* `POST /api/submissions/{id}/missing-documents` — strict document-only form.
* `GET /api/submissions/{id}/missing-items` — lists open and resolved items.
* `POST /api/submissions/{id}/missing-items/{itemId}/resolve` — closes an item.
* `POST /api/submissions/{id}/reminders` — reminds the submitter about open items.

```json
{
  "items": [
    {
      "label": "Signed recommendation letter",
      "note": "Please upload the signed copy",
      "documentType": "RECOMMENDATION_LETTER",
      "reason": "Unsigned copy received",
      "dueAt": "2026-11-30T17:00:00Z",
      "message": "The letter must carry the supervisor's signature."
    }
  ]
}
```

Missing items are either `INFORMATION` or `DOCUMENT` requests and are `OPEN`
until resolved. Uploading a document with a matching `documentType`
automatically resolves open document requests of that type, and a submitter
reply resolves open information requests. Reminders are written to the
notification outbox as `submission.reminder_sent` and delivered asynchronously
when email delivery is enabled.

The configured multipart and object size limits are enforced from
`S3_MAX_FILE_BYTES` (default 15 MB) with a separate request envelope limit
`S3_MAX_REQUEST_BYTES` (default 16 MB). Upload cleanup is attempted if the
corresponding database transaction rolls back; deletion failures are logged and
require periodic orphan-object reconciliation when S3 is enabled. The
backend does not scan files for malware; deploy an appropriate scanning and
content-retention policy before accepting untrusted uploads. Requests over the
configured limit return `413 Payload Too Large`. Downloads use a five-minute
async request timeout by default, configurable with `ASYNC_REQUEST_TIMEOUT`.

### API Access Control

Intake operations (reception checklist, missing items, reminders, submit,
confirm, reject, forward, register, and request-information) are restricted to:

* `ADMINISTRATOR`
* `INNOVATION_COORDINATOR`
* `RECEPTIONIST`
* `FACT_FINDING_OFFICER`

Reviewers and sector officers may also request information and manage missing
items and reminders for cases they can see; they cannot change the reception
checklist, register, forward, confirm, reject, or otherwise transition a case.

Submitters may create submissions, update their own drafts, submit, reply to an
information request, and upload documents to their own brief. They cannot
register, forward, confirm, reject, or transition cases.

Submission list and global search additionally support:

* `OBSERVER`
* `SUBMITTER`
* `REVIEWER`
* `SECTOR_OFFICER`

These read roles use database-enforced row-level visibility: submitters see
their own cases, reviewers see assigned cases, and sector officers see cases
routed to their sectors. Administrators and the operational roles above see all
cases where their endpoint permission allows it. Observers are read-only.

### Submitter Home

`GET /api/me/submissions` returns only submissions whose `submitterId` matches
the authenticated subject, and `GET /api/me/submissions/{id}` returns one
submitter-owned brief. Both expose `pendingAction`, `waitingForYou`, and
`waitingSince` when the submitter has work to do, and omit staff-only fields.
The list accepts `tab=BRIEFS|SERVICE_REQUESTS`; invoices and bookings are
separate modules. `GET /api/me/capabilities` reports the submitter's own
actions (create, edit, submit, respond, upload, upload payment proof, book) and
the availability of every home module. Briefs, service requests, invoices and
payments (D4), and bookings (F1) are all `AVAILABLE`.

Submitters may create submissions, update and submit their own drafts, reply to
an information request, and upload documents while their brief is `DRAFT`,
`SUBMITTED`, or `AWAITING_INFORMATION`. Attempts to register, forward, confirm,
reject, transition, modify another submitter's draft, or mark a document as
verified return `403` with the safe permission envelope.

Administrators, Innovation Coordinators, Receptionists, and Fact-Finding
Officers may set `submitterId` when creating a case for another person.
For backwards compatibility, omitted values default to the registering
principal; the persisted field remains separate from `registeredBy`.

The W3 submitter home responses are read-only and omit staff-only fields.
Submitter-scoped workflow commands remain on the submission endpoints and return
the standard submission response.

### Finance and Facilities

Invoices are owner-scoped by `customerEmail == JWT subject`. A submitter lists
and reads only their own invoices with `GET /api/me/invoices` and
`GET /api/me/invoices/{id}`; another submitter's invoice, proof or receipt is
reported as `404`. While the invoice is `WAITING_FOR_PROOF`, the owner uploads
the bank reference, amount, paid date and file with
`POST /api/me/invoices/{id}/proof` (or the D4 alias
`POST /api/invoices/{id}/evidence`). The invoice then moves to
`WAITING_FOR_CHECK`. Proof and receipt files are available through the
owner-scoped `/api/me/invoices/{id}/proof/file` and
`/api/me/invoices/{id}/receipt[/download]` endpoints.

Finance Officers and Administrators create invoices with `POST /api/invoices`,
list them with `GET /api/invoices?status=`, verify or reject payment with
`POST /api/invoices/{id}/verify?proofId=` or
`POST /api/invoices/{id}/reject` (`reason` + `proofId`), and issue a receipt with
`POST /api/invoices/{id}/receipt`. The `proofId` is the `paymentProof.id`
returned on the invoice. Receipts are issued only after payment is `PAID`.
`GET /api/finance/summary` returns invoice and income totals.

Submitters list and create their own facility bookings with
`GET|POST /api/me/bookings`, read one with `GET /api/me/bookings/{id}`, and
cancel a pending or approved booking with
`POST /api/me/bookings/{id}/cancel`. Staff approve, reject, reschedule, check in
and check out bookings through `/api/bookings`. Facilities are listed with
`GET /api/facilities` and managed with `POST /api/facilities` and
`PATCH /api/facilities/{id}/status` and
`PATCH /api/facilities/{id}/safety-pass`. Set `requiresSafetyPass` on facility
creation or use the safety-pass endpoint; CNC departments default to requiring
the CNC pass. Overlapping active bookings return `409`,
as does a booking at a facility in `MAINTENANCE`; the requested attendee count
must not exceed the facility capacity.

The existing Waluube notification outbox is a PostgreSQL-backed external-consumer
boundary for durable asynchronous delivery. This repository does not provide a
Kafka topic or Kafka consumer; a separate polling or CDC bridge is required
before integrating Kafka.

**Frontend availability:** This backend repository does not contain the Reception, All Submissions, My Submissions, Case File, or Overview frontend screens. It provides the API endpoints required to support these interfaces.

---

## Authentication Configuration

The backend issues short-lived bearer JWTs through `POST /api/auth/login`.
Accounts cannot self-register; the first Administrator is bootstrapped from
Railway secrets, and only Administrators can create additional accounts through
`POST /api/admin/users`. Assisted submission can create a minimal `SUBMITTER`
account and returns a one-time temporary password plus a single-use
`setPasswordToken`/`setPasswordUrl`; the login response sets
`mustChangePassword`, and the submitter changes it with
`POST /api/auth/change-password`. A submitter can alternatively choose their own
password with `POST /api/auth/set-password` using the setup token, which is valid
for 72 hours and can be used once. Passwords are stored as PBKDF2 hashes and are
never returned by the API.

Configure the following environment variables in the deployment environment.

| Environment Variable | Description |
| -------------------- | ----------- |
| `JDBC_DATABASE_URL` | PostgreSQL JDBC URL, beginning with `jdbc:postgresql://`. |
| `DB_USER`, `DATABASE_PASSWORD` | PostgreSQL credentials. |
| `JWT_SECRET` | Base64-encoded random secret with at least 32 bytes; required on hosted deployments. |
| `JWT_ISSUER_URI` | Issuer URI embedded in and checked against each JWT. |
| `JWT_AUDIENCE` | Audience required for this API; defaults to `unipod-erp-api`. |
| `JWT_ACCESS_TOKEN_TTL` | Token lifetime as a Spring duration; defaults to `PT15M` and cannot exceed one hour. |
| `JWT_REFRESH_TOKEN_TTL` | Refresh token lifetime as a Spring duration; defaults to `P14D` and cannot exceed 30 days. |
| `BOOTSTRAP_ADMIN_EMAIL` | Email for the first Administrator account. |
| `BOOTSTRAP_ADMIN_PASSWORD` | Initial Administrator password (minimum 12 characters). |
| `CORS_ALLOWED_ORIGINS` | Comma-separated list of exact browser origins allowed to call the API. |
| `WEBAUTHN_RP_ID` | Required on deployments: passkey relying-party ID (the frontend hostname, without scheme or port). The `local` profile defaults to `localhost`. |
| `WEBAUTHN_ORIGINS` | Required on deployments: comma-separated exact frontend origins accepted for passkey ceremonies. The `local` profile defaults to `http://localhost:5173` and `http://localhost:3000`. |
| `APP_PUBLIC_BASE_URL` | Frontend base URL used in password-setup links; defaults to `http://localhost:5173` until a public frontend is deployed. |
| `DEPARTMENTS_BOOTSTRAP_ENABLED` | Ensures the fixed operations departments exist at startup; defaults to `true`. |
| `MULTIMEDIA_DEPARTMENT_NAME` | Sector name for the Multimedia department; defaults to `Multimedia`. |
| `MULTIMEDIA_NOTIFICATION_EMAIL` | Notification address for the Multimedia sector. Defaults to the `multimedia@unipod.test` placeholder and logs a warning until a real address is set. |
| `MULTIMEDIA_FACILITY_NAME` | Bookable facility created for the Multimedia department; defaults to `Multimedia Studio`. |
| `MULTIMEDIA_FACILITY_LOCATION` | Optional location for the Multimedia facility. |
| `MULTIMEDIA_FACILITY_CAPACITY` | Capacity for the Multimedia facility; defaults to `10`. |
| `JWT_ROLES_CLAIM` | JWT claim containing role names. Defaults to `roles`. |
| `JWT_SUBJECT_CLAIM` | JWT claim used as the authenticated user identifier. Defaults to `sub`. |
| `DOCUMENTS_ORGANISATION_NAME` | Name printed at the top of invoice, receipt and report PDFs. |
| `DOCUMENTS_ADDRESS` | Address lines for printed documents; separate lines with `\|`. |
| `DOCUMENTS_CONTACT` | Phone and email line for printed documents. |
| `DOCUMENTS_BANK_DETAILS` | How to pay, printed on invoices; separate lines with `\|` (bank, account name, account number, branch). |
| `DOCUMENTS_FOOTER` | Footer text on every printed document. |
| `NOTIFICATION_EMAIL_ENABLED` | Enables the scheduled outbox email worker; defaults to `false`. |
| `NOTIFICATION_EMAIL_PROVIDER` | How the worker sends email: `smtp` (default) or `emailjs`. Use `emailjs` on hosts that block outbound SMTP. |
| `EMAILJS_SERVICE_ID`, `EMAILJS_TEMPLATE_ID` | EmailJS service and template. The template uses `{{to_email}}` as To, `{{subject}}` as Subject and `{{message}}` as Content. |
| `EMAILJS_PUBLIC_KEY`, `EMAILJS_PRIVATE_KEY` | EmailJS account keys. Turn on "Allow EmailJS API for non-browser applications" in the EmailJS account security settings. Keep the private key secret. |
| `NOTIFICATION_EMAIL_FROM` | Sender address for forwarding notifications. |
| `NOTIFICATIONS_RECEPTION_EMAIL` | Reception mailbox notified when a brief is submitted or a submitter replies. Leave blank to skip those notifications. |
| `SMTP_HOST`, `SMTP_PORT` | SMTP server and port (port defaults to `587`). |
| `SMTP_USERNAME`, `SMTP_PASSWORD` | SMTP credentials when required by the provider. |
| `SMTP_AUTH`, `SMTP_STARTTLS` | SMTP authentication and STARTTLS toggles (both default to `true`). |
| `SMTP_STARTTLS_REQUIRED` | Requires STARTTLS when enabled (defaults to `true`). |
| `NOTIFICATION_OUTBOX_POLL_INTERVAL` | Worker delay as a Spring duration (defaults to `PT15S`). |
| `S3_STORAGE_ENABLED` | Uses S3-compatible object storage for uploads; defaults to `false`, which stores document bytes in Postgres. |
| `S3_BUCKET` | Required bucket when S3 is enabled. |
| `AWS_REGION` | Storage region; defaults to `us-east-1`. |
| `S3_ENDPOINT` | Optional S3-compatible endpoint, such as a private object-storage service. |
| `S3_PATH_STYLE_ACCESS` | Enables path-style bucket addressing (defaults to `true`). |
| `S3_MAX_FILE_BYTES` | Maximum stored file size in bytes (defaults to `15728640`, 15 MB). |
| `S3_MAX_REQUEST_BYTES` | Multipart request envelope limit in bytes (defaults to `16777216`, 16 MB). |
| `APP_PUBLIC_BASE_URL` | Frontend base URL used to build password-setup links; defaults to `http://localhost:5173` until a public frontend is deployed. |

Use the AWS SDK default credential provider chain for S3 credentials (for
example, a workload IAM role or `AWS_ACCESS_KEY_ID` and
`AWS_SECRET_ACCESS_KEY`). Do not place credentials in `S3_ENDPOINT` or commit
them to the repository. Configure a real SMTP sender and S3 bucket before
enabling those integrations; leaving S3 disabled keeps document bytes in
Postgres and needs no additional configuration.

At startup the backend makes sure the Multimedia operations department exists
and switches it back on if it had been disabled; without it the multimedia
training and booking screens answer `409 Conflict`. It creates the sector and
one bookable facility the first time it runs, using the `MULTIMEDIA_*` values
above. The check is idempotent, safe when several replicas start together, and
does not run during tests. Set `MULTIMEDIA_NOTIFICATION_EMAIL` before go-live:
the default placeholder only exists so a fresh local database works without
hand-editing.

### JWT Role Mapping

Role values are mapped to Spring Security authorities by adding the `ROLE_` prefix.

For example:

| JWT Role                 | Spring Security Authority     |
| ------------------------ | ----------------------------- |
| `ADMINISTRATOR`          | `ROLE_ADMINISTRATOR`          |
| `INNOVATION_COORDINATOR` | `ROLE_INNOVATION_COORDINATOR` |
| `RECEPTIONIST`           | `ROLE_RECEPTIONIST`           |
| `FACT_FINDING_OFFICER`   | `ROLE_FACT_FINDING_OFFICER`   |
| `DEPARTMENT_COORDINATOR` | `ROLE_DEPARTMENT_COORDINATOR` |
| `FINANCE_OFFICER`        | `ROLE_FINANCE_OFFICER`        |
| `IP_LIAISON`            | `ROLE_IP_LIAISON`              |
| `OBSERVER`              | `ROLE_OBSERVER`                |
| `SUBMITTER`             | `ROLE_SUBMITTER`               |
| `REVIEWER`              | `ROLE_REVIEWER`                |
| `SECTOR_OFFICER`        | `ROLE_SECTOR_OFFICER`          |

The bootstrap account is created only when the user table is empty. Configure
both bootstrap variables together as deployment secrets; later restarts will not
replace existing credentials. If either value is missing, no administrator is
created and the API remains protected.

### Administrator sign-in

The bootstrap Administrator account is configured with
`BOOTSTRAP_ADMIN_EMAIL=alvin69david@gmial.com` and a password supplied only
through the deployment secret `BOOTSTRAP_ADMIN_PASSWORD`. Sign in through the
frontend sign-in page or `POST /api/auth/login` with that email and password.
The password is never stored in this repository; retrieve it from the backend
deployment environment.

The API signs tokens with HS256 and validates issuer and audience. Public
routes include health checks, the documented authentication flows (including
passkey assertion), and `GET /services/catalogue`; other application routes
require authentication. A fresh random signing key is used only for local
runs when `JWT_SECRET` is omitted; tokens from such runs are not valid after
restart.

Passkey sign-in uses WebAuthn. The browser/device performs local user
verification (such as fingerprint, face recognition, or screen lock); the
backend stores the public key, credential ID, owning user, signature counter,
and creation time, as well as short-lived registration and authentication
challenge data. It never receives biometric data. Keep email/password sign-in
available as a fallback. Configure
`WEBAUTHN_RP_ID` and `WEBAUTHN_ORIGINS` for the hostname and exact origin of
the browser frontend, not the backend API host. When the frontend runs at
`http://localhost:5173` and the API is hosted on Render, use `localhost` and
`http://localhost:5173` respectively. Passkeys require HTTPS on a public
frontend; localhost is allowed for development.

## Render Deployment

The repository-root `Dockerfile` builds the Spring Boot backend using Java 21.
Create a Render Web Service from this repository with the repository root as
the Docker build context and `Dockerfile` as its Dockerfile path. Select the
same region as the PostgreSQL instance; set the health-check path to
`/api/actuator/health`.

Keep the service's Start Command empty so Render uses the Dockerfile
`ENTRYPOINT`. The application binds to `0.0.0.0` by default (override with
`SERVER_ADDRESS` only if the platform requires it); Render does not support
IPv6, so never bind to `::1` or `127.0.0.1`. Deploy one commit at a time:
pushing or merging again while a deploy is still starting cancels it and
rolls back to the previous live version. JVM startup on the free plan can
take several minutes, and Render recommends the `1c-2g` plan or higher for
JVM services in Docker.

The deployed API base URL is `https://backend-unipod.onrender.com/api`.
The OpenAPI `servers` list includes this production URL and the relative `/api`
path for local development.

Configure these variables on the Web Service using Render's private PostgreSQL
connection details (do not use the external database URL):

| Variable | Value |
| -------- | ----- |
| `PORT` | `10000` |
| `JDBC_DATABASE_URL` | `jdbc:postgresql://dpg-dbo6m5nf3r2c73aasfq0-a:5432/unipod_erp` |
| `DB_USER` | Render database username |
| `DATABASE_PASSWORD` | Render database password |
| `JWT_SECRET` | Base64-encoded random secret with at least 32 bytes |
| `JWT_ISSUER_URI` | `https://backend-unipod.onrender.com` |
| `JWT_AUDIENCE` | `unipod-erp-api` |
| `BOOTSTRAP_ADMIN_EMAIL` | Initial Administrator email |
| `BOOTSTRAP_ADMIN_PASSWORD` | Initial password, at least 12 characters |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` (add `http://localhost:3000` only if you use that origin too) |
| `WEBAUTHN_RP_ID` | `localhost` |
| `WEBAUTHN_ORIGINS` | `http://localhost:5173` (add `http://localhost:3000` only if you use that origin too) |
| `APP_PUBLIC_BASE_URL` | `http://localhost:5173` |

Password-setup links point to `APP_PUBLIC_BASE_URL` and only work for users
whose browser can reach the frontend at that address. Keep the localhost value
for local testing; set it to the deployed frontend URL before sending setup
links to other users.

The database connection above uses the private Render hostname, port `5432`,
and database `unipod_erp`. Keep the database inbound rule private for
Render-to-Render traffic. Never commit database credentials or other secrets
to the repository. The free Render PostgreSQL plan expires; upgrade it before
using it for persistent production data.

Registration, forwarding, and lifecycle operations are restricted to
Administrators, Innovation Coordinators, Receptionists, and Fact-Finding
Officers. Reviewers and Sector Officers may request information and manage
missing items for cases they can see, but cannot register, forward, or
transition a case. Submitters may create submissions, update and submit their
own drafts, reply to information requests, and upload documents to their own
briefs. Submission list and search access additionally supports Observers,
Submitters, Reviewers, and Sector Officers, with row-level visibility
described above.

The demonstration catalog and ten demonstration submissions are opt-in. To
enable them for a dedicated demo database, set the PostgreSQL connection option
`app.demo_seed=true`; production connections must not set this option.

Database URL, username, and password must be supplied through environment variables or a secrets manager; the application does not fall back to a local database.

Set `SPRING_PROFILES_ACTIVE` only when selecting a profile that actually exists in the deployment. The application does not silently activate a development profile.

Never commit real database credentials, access tokens, or other secrets to the repository.

---

## Database Migration and Existing Records

Before applying the workflow migration to an existing database, check for registered student submissions that do not satisfy the new database constraints.

This includes older non-draft student cases whose recommendation-letter status was missing.

The previous PostgreSQL `CHECK` constraint could allow those records because a `NULL` result passes a check constraint.

Correct existing records using their actual recommendation-letter status before applying the migration.

Do not infer a recommendation-letter status from missing data.

Do not edit a migration after it has already been applied.

Run the following SQL query:

```sql
SELECT id, recommendation_letter_status
FROM submissions
WHERE stage <> 'DRAFT'
  AND category = 'STUDENT'
  AND (
      student_number IS NULL
      OR length(btrim(student_number)) = 0
      OR programme IS NULL
      OR length(btrim(programme)) = 0
      OR supervisor IS NULL
      OR length(btrim(supervisor)) = 0
      OR recommendation_letter_status IS NULL
      OR recommendation_letter_status NOT IN (
          'VERIFIED',
          'SUBMITTED',
          'ONE_FILE',
          'NOT_REQUIRED'
      )
  );
```

After correcting any returned records:

1. Rerun the query.
2. Confirm that it returns no rows.
3. Verify that the existing records satisfy the new constraints.
4. Apply the workflow migrations, including V5 for the sector catalog and
delivery/storage integration metadata and V27 for the completed W1 intake
workflow.
5. Deploy the updated backend.

V5 adds a sector foreign key as `NOT VALID` so existing sector UUIDs do not
block migration. Before enabling forwarding on an upgraded database, map each
existing non-null sector UUID to its real sector name and notification address,
then insert the corresponding sector row using that same UUID. Do not invent
sector names or notification addresses. Find any unmapped references after
migration with:

```sql
SELECT DISTINCT s.responsible_sector_id
FROM submissions s
LEFT JOIN sectors sector ON sector.id = s.responsible_sector_id
WHERE s.responsible_sector_id IS NOT NULL
  AND sector.id IS NULL;
```

New and changed sector references are checked by the foreign key. Only active
catalog sectors may be selected when forwarding a case.

---

## API Error Handling

Errors use RFC 9457 `application/problem+json` responses. This replaces the
previous custom `ApiErrorResponse` response shape; workflow success responses
are unchanged by the error-format refactor.

Problem responses include `type`, `title`, `status`, `detail` (the human
reason) and `code` (a machine-readable reason the frontend can switch on).
Unexpected server errors also include a safe `reference` support ID.

Status codes follow the assignment doc: `403` for permission, `409` for a gate
or conflict, `422` for validation. Validation errors (`code: VALIDATION_FAILED`)
also carry `errors`, a list of `{ "field", "message" }`. Malformed requests
(broken JSON, a parameter of the wrong type, a missing parameter) stay `400`.

Client errors include a safe summary describing the problem.

Unexpected server errors return:

* A generic error message.
* A support reference ID.

Internal exception details, stack traces, and validation internals are never exposed in API responses.

Unexpected exceptions are recorded in the server logs for diagnostic purposes.

The API must not expose sensitive implementation details to clients.

---

## Testing the API with Postman

For the endpoint-by-endpoint checklist and importable Postman collection
covering every OpenAPI operation, see [`POSTMAN_TESTING.md`](./POSTMAN_TESTING.md).
The collection and local/Render environment templates are in
[`postman/`](./postman/).

### 1. Start PostgreSQL and the Backend

Start PostgreSQL and create the database configured by `JDBC_DATABASE_URL`.

For local development, create and use this database:

`makerere_hub_db`

Configure the required environment variables:

```powershell
$env:DATABASE_PASSWORD="your_database_password"
$env:DB_USER="your_database_username"
$env:JDBC_DATABASE_URL="jdbc:postgresql://localhost:5432/makerere_hub_db"
$env:JWT_ISSUER_URI="http://localhost:8080"
$env:JWT_AUDIENCE="unipod-erp-api"
$env:BOOTSTRAP_ADMIN_EMAIL="admin@example.com"
$env:BOOTSTRAP_ADMIN_PASSWORD="use-a-unique-password-of-at-least-12-characters"
```

From the `UnipodERPBackend` directory, start the backend using Windows PowerShell:

```powershell
$env:SPRING_PROFILES_ACTIVE="local"
.\mvnw.cmd spring-boot:run
```

On Linux/macOS:

```bash
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

### 2. Obtain a Bearer Access Token

The backend issues a short-lived access token from `POST /api/auth/login`.
Use credentials for an existing provisioned account; public account
registration is disabled. Login returns `accessToken`, `expiresAt`, and
`mustChangePassword`. Accounts created by assisted submission must change their
temporary password with `POST /api/auth/change-password`.

The authenticated user must have one of the following roles for intake
operations:

* `ADMINISTRATOR`
* `INNOVATION_COORDINATOR`
* `RECEPTIONIST`
* `FACT_FINDING_OFFICER`

Reviewers and Sector Officers may additionally request information and manage
missing items for cases they can see; they cannot register, forward, confirm,
reject, or transition cases. Observers have read-only list and search access.

Submitters can also authenticate. They may create a submission for themselves,
update and submit their own drafts, reply to an information request, and upload
documents to their own brief; they cannot register, forward, confirm, reject, or
transition cases.

Do not put real access tokens or account passwords in the repository, a
collection, or a shared Postman environment.

### 3. Configure Postman

Create a Postman environment containing the following variables:

| Variable       | Value                                   |
| -------------- | --------------------------------------- |
| `baseUrl`      | `http://localhost:8080/api`             |
| `accessToken`  | Your valid access token                 |
| `submissionId` | ID returned when creating a submission. |

For protected requests, the collection uses the access token obtained by its login request. Log in again when it expires. Ensure JSON requests use `Content-Type: application/json`.

### 4. Create a Student Draft

Send:

`POST {{baseUrl}}/submissions`

Request headers:

```http
Content-Type: application/json
Authorization: Bearer {{accessToken}}
```

Request body:

```json
{
  "category": "student",
  "title": "Postman test submission",
  "purpose": "Validate submission intake",
  "problemAddressed": "The intake workflow needs verification",
  "studentNumber": "TEST-0001",
  "programme": "Engineering",
  "supervisor": "Test Supervisor",
  "recommendationLetterStatus": "submitted",
  "acceptedRulesVersion": "2026-01"
}
```

Expected response:

`201 Created`

Save the returned submission `id` in the Postman environment as:

`submissionId`

### 5. Submit, Register, and Forward the Submission

The submission response already contains a `BRF-{year}-{sequence}` tracking
reference. A submitter first submits the completed draft for reception review:

`POST {{baseUrl}}/submissions/{{submissionId}}/submit`

Expected response:

`200 OK`, with stage `SUBMITTED`.

Reception may then record receipt explicitly:

`POST {{baseUrl}}/submissions/{{submissionId}}/register`

Use the same authorization configuration.

Expected response:

`200 OK`

The response should contain:

* The registered submission.
* Stage: `SUBMITTED`.
* The same tracking reference that was assigned when the draft was created.

Repeating this registration request should return:

`409 Conflict`

Reception can instead use `POST {{baseUrl}}/submissions/{{submissionId}}/forward`
with `{"sectorId":"<active-sector-uuid>","note":"Optional handover note"}` to
register and forward a draft in one transaction. Every forward path requires a
complete reception checklist.

To close intake, use `POST {{baseUrl}}/submissions/{{submissionId}}/confirm-project`
with an optional `projectCode`, or `POST {{baseUrl}}/submissions/{{submissionId}}/reject`
with a required `reason`.

### 6. Verify Error Handling

Test the following scenarios:

| Test                                           | Expected HTTP Status |
| ---------------------------------------------- | -------------------- |
| Request without an access token                | `401 Unauthorized`   |
| Request with a token lacking an allowed role   | `403 Forbidden`      |
| Request containing an undeclared JSON property | `400 Bad Request`    |
| Request with an invalid field value            | `422 Unprocessable Content` |
| Request using an unknown submission UUID       | `404 Not Found`      |
| Registering an already registered submission   | `409 Conflict`       |

Error responses must use:

`application/problem+json`

Unexpected `500 Internal Server Error` responses must include a support reference without exposing stack traces or internal exception details.

---

## Running Automated Tests

From the `UnipodERPBackend` directory, run the following command in Windows PowerShell:

```powershell
.\mvnw.cmd test
```

On Linux/macOS:

```bash
./mvnw test
```

Database-backed integration tests require:

* A reachable, dedicated local test PostgreSQL database. The test suite runs Flyway migrations and writes test records; never point it at Render or another production database.
* A correctly configured database URL.
* Valid database credentials.
* Set `JDBC_DATABASE_URL`, `DB_USER`, and `DATABASE_PASSWORD` to that test database before running tests.

Ensure PostgreSQL is running and the required environment variables are configured before executing the integration tests.

---

## Security and Deployment Notes

1. Never commit database passwords, JWT tokens, or other secrets.
2. Always configure the trusted JWT issuer and audience in deployment.
3. Keep protected API routes secured through Spring Security.
4. Do not expose stack traces or internal exception details to clients.
5. Use exact allowed browser origins when configuring CORS.
6. Validate submission lifecycle transitions on the backend.
7. Preserve transactional consistency during registration and forwarding.
8. Do not modify database migrations that have already been applied.
9. Use a secrets manager or deployment environment variables for sensitive configuration.
10. Ensure that database-backed integration tests pass before deploying changes.

---

**Project:** Makerere Innovation Hub ERP
**Repository:** BACKEND-UNIPOD
**Component:** Backend REST API
**API Contract:** `openapi.yaml`

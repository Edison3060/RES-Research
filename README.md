# Research

A web application for penetration testers to log engagement activity in a structured, reviewable, auditable way. It captures *what was done* and *what was found*, with evidence, and exports a verified evidence pack for downstream triage and reporting.

Research is stage 1 of the **RES Suite**, a four-application security operations suite:

```mermaid
flowchart LR
    A["1. Research (Pentest Logging)\ncapture activity\n+ evidence pack"] -->|"JSON export"| B["2. Rescore (Audit & Triage)\nCVSS v4.0, findings,\nPDF reports"]
    B -->|"rescore-remediation/1"| C["3. Resolve (Remediation)\nassets, tickets, SLAs,\nretest verification"]
    C -->|"resolve-posture-export/0"| D["4. Result (Executive Posture)\nKPIs, compliance controls,\nboard briefs"]
```

- **Live suite**: [Research](https://research.weilong.dev) | [Rescore](https://rescore.weilong.dev) | [Resolve](https://resolve.weilong.dev) | [Result](https://result.weilong.dev)

The pentester stage is Research's job. Severity rating, CVSS scoring, CVE/CWE mapping, and client-facing reporting belong downstream in **Rescore**. The rule is *capture everything, judge nothing*: a log is raw activity, and judgment is someone else's job.

Most teams track pentest activity in a notebook or a shared document. Research replaces that with a multi-user system that keeps an audit trail, enforces who is allowed to approve what, versions every edit, and exports a structured evidence pack that Rescore ingests directly without manual retyping.

<p align="center">
  <img src=".github/assets/login.png" width="900" alt="Research sign-in page with email authentication and light/dark theme toggle" />
</p>

## What it does

Research has two roles, and what you can do depends on yours. Both roles are per-engagement, so a user's role in one engagement says nothing about their role in another.

Every signed-in user lands on a dashboard of their engagements, each shown as a card with its role badge, status, and due date. From there they open an engagement or join a new one with a short code. Anyone can create an engagement and become its leader, members join via a join code, and a pentester can work in multiple engagements across different leaders.

<p align="center">
  <img src=".github/assets/dashboard.png" width="900" alt="Research dashboard showing active security engagements with leader role and status badges" />
</p>

A member creates activity logs and edits their own while they are still drafts. Each log carries an activity type, a target, the tool used, an outcome, free-form tags, a markdown description and result, an optional syntax-highlighted code block, and image evidence. Once a log is submitted, the member can no longer edit it. A leader reviews submitted logs from a dedicated queue, approves or rejects them, and every rejection requires a comment.

A leader does everything a member does, plus manages the engagement: edits the scope and rules of engagement, generates or regenerates the join code, adds or removes members, transfers leadership, reviews and approves logs, and exports the evidence pack. Separation of duties is enforced on the server: only the leader can approve a submitted log or export the engagement.

<p align="center">
  <img src=".github/assets/engagement-scope.png" width="900" alt="Engagement detail page showing the scope and rules of engagement tab with in-scope targets, allowed and forbidden techniques, and emergency contacts" />
</p>

## The review workflow

A log moves through four states governed by an explicit server-side state machine. Each state declares its allowed transitions and role guards, and a flyweight registry maps the persisted enum to the behavior object. Illegal transitions return `409 Conflict` and unauthorized role attempts return `403 Forbidden`.

<p align="center">
  <img src=".github/assets/log-submitted.png" width="900" alt="Submitted log detail view showing the leader-only approve and reject action bar" />
</p>

| From | Action | To | Who | Guard |
|---|---|---|---|---|
| Draft | Submit | Submitted | Author or leader | |
| Submitted | Approve | Approved | Leader only | |
| Submitted | Reject | Draft | Leader only | comment required |
| Approved | Export | Exported | Leader only | |
| Exported | Re-export | Exported (unchanged) | Leader only | creates a new audit event |

Re-exporting an already-exported log leaves the log immutable and records a fresh audit event so the trail proves when the pack was regenerated.

## Version history and audit trail

Every log edit snapshots a full copy of the editable fields rather than a diff, so reviewers see exact historical versions. Any member can inspect the edit history of a log; only the leader sees the engagement audit trail.

The audit trail is driven by Spring application events (`LogTransitionedEvent`) handled by a `@TransactionalEventListener` in the same database transaction as the state transition. If a transition rolls back, its audit row rolls back with it, leaving no orphan audit records.

<p align="center">
  <img src=".github/assets/audit-log.png" width="900" alt="Engagement audit log showing state transitions, actors, and UTC timestamps" />
</p>

## Markdown and attachments

Descriptions and results are written in markdown and rendered to sanitized HTML on read. The backend parses with `flexmark-java` and strips unsafe markup with the **OWASP Java HTML Sanitizer**, while keeping raw markdown in PostgreSQL for editing.

Image attachments are validated by magic bytes via **Apache Tika** (PNG, JPEG, GIF, and WebP only; spoofed file extensions are rejected) and stored outside the web root organized by engagement and log.

<p align="center">
  <img src=".github/assets/log-markdown.png" width="900" alt="Log detail page showing rendered markdown, syntax-highlighted command snippet, and outcome badges" />
</p>

## Export and handoff to Rescore

A leader exports an engagement in three formats via a format-keyed Strategy and Factory:

- **JSON**: machine-readable evidence bundle containing raw markdown, metadata, and engagement context, built for direct upload into [Rescore](https://rescore.weilong.dev).
- **PDF**: auditor-facing evidence pack rendered with OpenHTMLtoPDF using the same sanitized HTML pipeline as the web UI.
- **CSV**: RFC 4180 tabular export for spreadsheet review.

Export is a state-changing `POST` action: every approved log included in the pack transitions to `EXPORTED` (immutable) and writes an audit event.

<p align="center">
  <img src=".github/assets/export-modal.png" width="900" alt="Export modal showing format selection (PDF, JSON, CSV) and the include-already-exported option" />
</p>

## Architecture

Research is split into a standalone React and Vite SPA (`frontend/`) and a standalone Spring Boot REST API (`backend/`) communicating over same-origin HTTP/JSON.

```mermaid
flowchart TD
    Browser["Browser\nReact SPA (Vite + Tailwind)"] -->|"same-origin HTTPS"| Proxy
    Proxy["Caddy (optional TLS profile) or host proxy\nautomatic HTTPS, SPA + /api routes"] --> Frontend["Frontend container\n(nginx, non-root)"]
    Proxy --> Backend["Backend (Spring Boot)\nSpring Security (session + CSRF)\nJPA / Hibernate, Flyway"]
    Backend --> DB[("PostgreSQL 16")]
```

## Tech stack

| Area | Technology |
|---|---|
| Backend | Spring Boot 4.1.1, Java 21, Maven |
| Persistence | Spring Data JPA / Hibernate, PostgreSQL 16, Flyway |
| Security | Spring Security, `HttpOnly`/`Secure`/`SameSite=Lax` session cookies, CSRF token, BCrypt, auth rate limiting |
| Markdown and uploads | flexmark-java, OWASP Java HTML Sanitizer, Apache Tika |
| Reporting | OpenHTMLtoPDF (PDF), Jackson (JSON), RFC 4180 CSV |
| Frontend | React 18.3, Vite 6.4, TypeScript 5.6, Tailwind CSS 3.4 |
| Containers and TLS | Multi-stage non-root Docker images (digest-pinned), optional Caddy HTTPS profile |
| CI/CD | GitHub Actions with Testcontainers, Semgrep SAST, Trivy (filesystem + container image scans), SSH host-key pinned CD |

## Security

- **Authentication and anti-enumeration**: Server-side sessions with BCrypt password hashing. Registration returns a generic `202 Accepted` regardless of whether an email already exists, and login failures return a single generic error.
- **Per-IP authentication rate limiting**: Limits each client IP to 20 login attempts per minute and 5 registration attempts per 10 minutes by default (`429 Too Many Requests` with `Retry-After`), including malformed JSON payloads.
- **Server-side authorization**: Every engagement endpoint verifies membership. Non-members receive `404` to prevent engagement enumeration, while active members attempting leader-only actions receive `403`.
- **Input and browser hardening**: Cookie-based CSRF token echoed on unsafe requests, strict OWASP HTML allowlist sanitization, Apache Tika magic-byte validation, Content Security Policy, and `X-Frame-Options: DENY`.

## Running it locally

Docker and Docker Compose are the only prerequisites:

```bash
# 1. Configure environment variables
cp .env.example .env
# Edit .env and set POSTGRES_PASSWORD

# 2. Start PostgreSQL, backend, and frontend
docker compose --profile app up --build
```

- Frontend: `http://localhost:5173`
- Backend API: `http://localhost:8080`
- PostgreSQL: `localhost:5432`

For direct local development, start Postgres with `docker compose up -d db`, then run `mvn spring-boot:run` in `backend/` and `npm install && npm run dev` in `frontend/`.

## Production HTTPS

An opt-in Caddy `tls` Compose profile provides automatic Let's Encrypt HTTPS, HSTS, CSP, and `/api/*` forwarding without stripping `/api`:

```dotenv
APP_ENABLE_TLS=true
APP_DOMAIN=research.example.com
ACME_EMAIL=admin@example.com
```

```bash
docker compose -f docker-compose.yml -f docker-compose.prod.yml --profile app --profile tls up -d --build
APP_DOMAIN=research.example.com sh scripts/verify-https.sh
```

If an existing host reverse proxy already terminates TLS, keep `APP_ENABLE_TLS=false` and forward `/api/*` to loopback backend port `8090` and all other paths to frontend port `8081`.

## Continuous integration

Every push runs GitHub Actions with real PostgreSQL Testcontainers integration tests, frontend lint/typecheck/build, Semgrep SAST, Trivy dependency/secret/misconfiguration/container-image scans, and a PostgreSQL backup/restore recovery drill on `main`. Production deployments pin the SSH host key (`PROD_SSH_HOST_FINGERPRINT`) and deploy the exact CI-verified commit SHA.

## Project layout

| Path | Description |
|---|---|
| `backend/` | Spring Boot API, domain review state machine, Flyway migrations, integration tests |
| `frontend/` | React 18 + Vite 6 + TypeScript + Tailwind CSS SPA |
| `docker-compose.yml` / `docker-compose.prod.yml` | Local development and production Compose stacks |
| `Caddyfile` | Optional production HTTPS proxy and security headers |
| `.env.example` | Documented environment template |
| `scripts/` | HTTPS verification, recovery drill, and test helper scripts |
| `.github/workflows/ci.yml` | CI/CD pipeline (tests, Semgrep, Trivy, container scans, SSH CD) |

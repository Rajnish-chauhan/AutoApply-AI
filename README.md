# AutoApply AI (`AutoApplyJOB`)

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![CI: GitHub Actions](https://img.shields.io/badge/CI-GitHub_Actions-2088FF.svg)](.github/workflows/ci.yml)
[![Java](https://img.shields.io/badge/Java-25_LTS-orange.svg)](#tech-stack)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.2.1-6DB33F.svg)](#tech-stack)
[![Spring AI](https://img.shields.io/badge/Spring_AI-2.1.1-6DB33F.svg)](#tech-stack)
[![React](https://img.shields.io/badge/React-19.3.1-149ECA.svg)](#tech-stack)
[![Tailwind CSS](https://img.shields.io/badge/Tailwind_CSS-4.3.5-38BDF8.svg)](#tech-stack)

An enterprise-grade, full-stack **Autonomous Job Search, ATS Form Autofill, AI Evaluation, and Recruiter Outreach Platform** built with **Java 25 + Spring Boot 4.2.1 + Spring AI 2.1.1 + Microsoft Playwright + Polyglot Persistence (PostgreSQL, MySQL, MongoDB, Redis) + React 19.3**.

> Engineered by **[Rajnish Chauhan](https://rajnishsystems.in)**

---

## Table of Contents

- [Core Capabilities](#core-capabilities)
- [Engineering & Architectural Highlights](#engineering--architectural-highlights)
- [System Architecture](#system-architecture)
- [Tech Stack](#tech-stack)
- [Repository Structure](#repository-structure)
- [Quick Start](#quick-start)
  - [Option A: Standalone Local Mode (No Docker Required)](#option-a-standalone-local-mode-no-docker-required)
  - [Option B: Full Polyglot Stack (Docker Compose)](#option-b-full-polyglot-stack-docker-compose)
  - [Playwright Browser Setup](#playwright-browser-setup)
- [Environment Configuration](#environment-configuration)
- [REST API Overview](#rest-api-overview)
- [Testing & CI](#testing--ci)
- [License](#license)

---

## Core Capabilities

- **Autonomous Multi-Platform Job Discovery & Application**
  - Searches **Indeed**, **Naukri**, **LinkedIn**, and web career portals via persistent Playwright browser sessions with human-paced random delays and configurable daily safety caps (`Account Safety Mode`).
  - **3-Layer Form Autofill**: Resolves screening questions from the candidate `QA Vault` first, falls back to Spring AI form inference, and routes low-confidence edge cases into the human-in-the-loop **Review Queue** (`Doubt Queue`).
  - Background **Status Tracker** scans applied portals and supports RFC-4180 **CSV Export** on **Applications**.

- **Dual-Engine Runtime AI (`Spring AI 2.1.1`)**
  - Hot-switches at runtime between **Local Ollama** (`qwen2.5-coder:7b` / any pulled model) and **Cloud Providers** (**OpenAI**, **Google Gemini**, **Anthropic Claude**, **DeepSeek**, **Groq**, **OpenRouter**, or custom OpenAI-compatible REST endpoints) with automatic API-key prefix detection and live connection verification.
  - **RAG AI Assistant Chat**: Combines parsed PDF resume context, candidate profile/QA Vault, live web market search, application history, and execution logs — plus executable `[COMMAND: ...]` actions to update queries or QA answers directly from chat.

- **Email Outreach CRM, Drafts & Live SMTP Verification**
  - Full **Email Outreach** composer (`Pending | Drafts` tabs, `Compose Email` freeform mode, separated `To`, `Subject`, and plain-text `Message` fields, `mailto:` fallback, AI cover letter drafting, and **OpenPDF AI-Tailored Resume PDF** generation/attachment).
  - Real-time **Outbound Email (SMTP)** handshake verifier (`JavaMailSenderImpl.testConnection()`) requiring valid hostname/port/email formatting and live server authentication before marking email delivery as **Connected**.

- **Resilient Resume Ingestion & Modern Workspace UI**
  - Spring AI `PagePdfDocumentReader` extracts and normalizes text from uploaded PDF resumes into MongoDB + Redis + an in-memory/disk fallback so indexing works cleanly even in standalone local setups.
  - Clean SaaS workspace in **React 19 + Tailwind CSS v4** featuring **Light / Dark / System** themes (zero-FOUC inline bootstrap), live **Server-Sent Events (SSE)** automation logs, **Dashboard Analytics** (outcome donut + platform breakdown), and **single sticky-header saves** with snapshot-diff dirty tracking.

---

## Engineering & Architectural Highlights

| Architectural Decision | Why It Matters |
|---|---|
| **Purpose-Driven Polyglot Persistence** | Separated OLTP relational entities (**PostgreSQL** `@Primary`: profiles, settings, jobs, encrypted credentials), outreach CRM & analytics (**MySQL**: contacts, email logs, working drafts, daily snapshots), document/chunk stores (**MongoDB**: PDF resumes, scraped JDs, RAG chat, logs), and hot-path rate limiting/dedup (**Redis**). |
| **Java 25 Virtual Threads + Playwright Thread Affinity** | `spring.threads.virtual.enabled=true` keeps API & I/O responsive while `BotOrchestratorService` executes all `Playwright` `BrowserContext` / `Page` operations strictly on the owning automation thread with an approved-job drain queue. |
| **AES-256-GCM Credential Encryption** | `CryptoService` encrypts portal passwords, SMTP secrets, and Cloud AI API keys at rest with authenticated AES-256-GCM before persisting to PostgreSQL (`GET` responses return boolean presence flags, never raw secrets). |
| **Domain Separation: Drafts vs. Telemetry** | Working emails (`OutreachDraft`) support full upsert/edit/delete lifecycles in MySQL without polluting immutable send logs (`OutreachEmailLog`), auto-cleaning drafts upon successful SMTP dispatch. |
| **Boundary Validation & ProblemDetails** | Jakarta Bean Validation (`@Valid`, `@Email`, `@Min/@Max`, `@Pattern`) on request records backed by a global `@RestControllerAdvice` emitting RFC-9457/7807 `ProblemDetail` error payloads. |
| **Candidate Prompt Isolation** | `SystemPrompts` strictly separates assistant identity prompts from candidate-authored documents so generated cover letters and tailored resumes never leak internal tooling metadata. |

---

## System Architecture

```mermaid
flowchart LR
    UI["React 19.3 + Vite 8.4\nTailwind CSS v4 · Recharts"] -->|"REST + SSE + WebSocket"| API["Spring Boot 4.2.1 API\nJava 25 Virtual Threads"]

    subgraph AI["Spring AI 2.1.1 Runtime Factory"]
        Factory["DynamicAiClientFactory"]
        Ollama["Local Ollama\n(e.g. qwen2.5-coder:7b)"]
        Cloud["Cloud LLMs\n(OpenAI · Gemini · Claude · DeepSeek · Groq)"]
        Factory --> Ollama
        Factory --> Cloud
    end

    subgraph AUTO["Browser & Outreach Engines"]
        Bot["BotOrchestratorService\n(Playwright Single-Thread Loop)"]
        Autofill["3-Layer FormAutofiller"]
        Smtp["SmtpOutreachService\n(TLS/SSL Verify + OpenPDF Attach)"]
        Bot --> Autofill
    end

    subgraph DATA["Polyglot Storage"]
        PG[("PostgreSQL 18\nProfiles · Jobs · Settings · AES Secrets")]
        MY[("MySQL 8.4\nContacts · Drafts · Email Logs · Metrics")]
        MG[("MongoDB 8.0\nPDF Chunks · Scraped JDs · Chat · Logs")]
        RD[("Redis 7.4\nSafety Caps · URL Dedup · Caches")]
    end

    API --> AI
    API --> AUTO
    API --> DATA
    AUTO --> AI
    AUTO --> DATA
```

---

## Tech Stack

| Layer | Technologies & Versions |
|---|---|
| **Language & Framework** | Java 25 LTS, Spring Boot `4.2.1`, Spring WebMVC, Spring Validation, Spring WebSocket, Spring Mail, Actuator |
| **AI & Document Processing** | Spring AI `2.1.1` (Ollama, OpenAI, Google GenAI, Anthropic, DeepSeek, PDF Document Reader), OpenPDF `4.0.1` |
| **Automation & Scraping** | Microsoft Playwright `1.66.1`, Jsoup `1.24.1`, Apache Commons CSV `1.14.1` |
| **Databases & Caching** | PostgreSQL 18, MySQL 8.4, MongoDB 8.0, Redis 7.4 (plus file-backed H2 `Postgres`/`MySQL` modes for standalone `local` runs) |
| **Security & API Docs** | AES-256-GCM (`CryptoService`), SpringDoc OpenAPI / Swagger UI `3.3.1` |
| **Frontend** | React `19.3.1`, React Router `7.18.8`, Vite `8.4.6`, Tailwind CSS `4.3.5`, Axios `1.23.0`, Recharts `3.11.3`, Lucide React `1.96.0` |
| **CI / Build** | Maven Wrapper (`mvnw` / `mvnw.cmd`), ESLint `10`, GitHub Actions (`.github/workflows/ci.yml`) |

---

## Repository Structure

```text
AutoApplyJOB/
├── .github/workflows/ci.yml                 # GitHub Actions CI: JDK 25 Maven tests + Node 24 lint & build
├── docker/                                  # Postgres & MySQL container initialization SQL scripts
├── docker-compose.yml                       # Postgres 18, MySQL 8.4, MongoDB 8, Redis 7.4, optional Ollama
├── .env.example                             # Environment variables template
├── autoapply-backend/
│   ├── pom.xml                              # Spring Boot 4.2.1, Spring AI 2.1.1, Java 25 dependencies
│   ├── mvnw / mvnw.cmd                      # Bundled Maven Wrapper
│   └── src/
│       ├── main/
│       │   ├── java/com/autoapply/
│       │   │   ├── ai/                      # DynamicAiClientFactory, Evaluator, Outreach, RAG Chat, Prompts
│       │   │   ├── automation/              # BotOrchestrator, PlaywrightManager, Crawler, Autofiller, Tracker
│       │   │   ├── config/                  # Dual JPA (Postgres & MySQL), Mongo, Redis, WebSocket, CORS
│       │   │   ├── domain/
│       │   │   │   ├── postgres/            # CandidateProfile, SearchSettings, JobApplication, PlatformCredential
│       │   │   │   ├── mysql/               # RecruiterContact, OutreachDraft, OutreachEmailLog, DailyMetricSnapshot
│       │   │   │   └── mongo/               # ResumeDocument, ScrapedJobDocument, AiChatMessageDocument, BotLogDocument
│       │   │   ├── security/                # CryptoService (AES-256-GCM)
│       │   │   ├── service/                 # ResumeParser, TailoredPdf, SmtpOutreach, ContactExtractor, Analytics
│       │   │   └── web/                     # REST Controllers, validated DTO records, GlobalExceptionHandler
│       │   └── resources/
│       │       ├── application.yml          # Default multi-DB production/docker configuration
│       │       ├── application-local.yml    # Standalone zero-Docker local profile (H2 PG/MySQL + Ollama)
│       │       └── application-dev.yml      # Development logging overrides
│       └── test/                            # Unit tests & @SpringBootTest H2 + MockMvc integration suite
└── autoapply-frontend/
    ├── index.html                           # Zero-FOUC theme bootstrap script + Inter/JetBrains Mono fonts
    ├── package.json                         # React 19.3.1, Vite 8.4.6, Tailwind CSS 4.3.5
    ├── vite.config.js                       # Vite dev proxy -> http://localhost:8080 (/api, /ws)
    └── src/
        ├── api/client.js                    # Typed domain REST wrappers
        ├── hooks/useBotStream.js            # Live SSE log + bot status stream & metrics polling
        ├── utils/                           # formState.js (snapshot diff), emailDraft.js (subject/body split)
        ├── components/
        │   ├── common/                      # MarkdownMessage, MetricCard, StatusBadge, TagChipInput, ThemeToggle
        │   ├── layout/                      # Sidebar, TopNavbar, StickyPageHeader
        │   └── ui/                          # Badge, Button, Card, Input, Switch, Toast, ThemeProvider
        └── pages/                           # Dashboard, History, Suggestions, Approvals, Contacts, Settings, Profile, Credentials
```

---

## Quick Start

### Prerequisites
- **Java 25 JDK** (Temurin / Oracle JDK 25)
- **Node.js 24+** & npm
- **Docker Desktop** (for Option B) *or* local **Ollama** (for zero-Docker local AI)

---

### Option A: Standalone Local Mode (No Docker Required)

Uses file-backed H2 databases in **PostgreSQL** and **MySQL** compatibility modes under `./data/` with local **Ollama** or any **Cloud API Key** configured in UI:

**1. Start Backend (`local` profile):**
```powershell
# Windows PowerShell
cd autoapply-backend
$env:SPRING_PROFILES_ACTIVE="local"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

```bash
# macOS / Linux
cd autoapply-backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

**2. Start Frontend (`http://localhost:5173`):**
```bash
cd autoapply-frontend
npm install
npm run dev
```

Open **`http://localhost:5173`**. Configure **Local Ollama** (e.g., `ollama pull qwen2.5-coder:7b`) or paste a **Cloud AI** API key under **AI & Preferences**.

---

### Option B: Full Polyglot Stack (Docker Compose)

Runs dedicated **PostgreSQL 18**, **MySQL 8.4**, **MongoDB 8.0**, **Redis 7.4**, and optionally **Ollama**:

```bash
cp .env.example .env
docker compose up -d
# Optional: start containerized Ollama too
docker compose --profile local-ai up -d
```

Then start backend & frontend:
```bash
cd autoapply-backend
./mvnw spring-boot:run
```
```bash
cd autoapply-frontend
npm install
npm run dev
```

- **Web App**: `http://localhost:5173`
- **REST API**: `http://localhost:8080/api`
- **Swagger UI**: `http://localhost:8080/swagger-ui.html`
- **Health Check**: `http://localhost:8080/actuator/health`

---

### Playwright Browser Setup

Automation attaches to Microsoft Edge by default. To install bundled Chromium for Playwright instead:

```bash
cd autoapply-backend
./mvnw exec:java -e -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.args="install chromium"
```

---

## Environment Configuration

All settings in `.env.example` have safe development defaults and can also be updated dynamically from the UI:

| Variable | Default | Purpose |
|---|---|---|
| `POSTGRES_HOST` / `PORT` / `DB` / `USER` / `PASSWORD` | `localhost:5432/autoapply_core` | Primary PostgreSQL OLTP datasource |
| `MYSQL_HOST` / `PORT` / `DB` / `USER` / `PASSWORD` | `localhost:3306/autoapply_outreach` | Secondary MySQL outreach CRM & analytics datasource |
| `MONGO_URI` | `mongodb://localhost:27017/autoapply_docs` | MongoDB document store (resumes, scraped jobs, chat, logs) |
| `REDIS_HOST` / `PORT` / `PASSWORD` | `localhost:6379` | Redis cache, rate-limiter, URL dedup set |
| `AUTOAPPLY_CRYPTO_SECRET` | `autoapply-default-dev-32byte-key!!` | Master secret for AES-256-GCM credential encryption |
| `OLLAMA_BASE_URL` / `OLLAMA_MODEL` | `http://127.0.0.1:11434` / `qwen2.5:7b` | Default local Ollama endpoint & model (`qwen2.5-coder:7b` in `local` profile) |
| `OPENAI_API_KEY`, `GOOGLE_GENAI_API_KEY`, `ANTHROPIC_API_KEY`, `DEEPSEEK_API_KEY` | *(empty)* | Optional fallback keys (can be managed encrypted via **AI & Preferences**) |

---

## REST API Overview

| Domain | Key Endpoints |
|---|---|
| **Dashboard & Bot Control** | `GET /api/dashboard/metrics` · `GET /api/dashboard/ai-status` · `GET /api/dashboard/logs` · `POST /api/dashboard/logs/clear` · `GET /api/dashboard/stream` (SSE) · `POST /api/dashboard/bot/{start\|pause\|stop}` |
| **Jobs & Review Queue** | `GET /api/jobs/history` · `GET /api/jobs/suggestions` · `POST /api/jobs/suggestions/{id}/mark-applied` · `GET /api/jobs/approvals` · `POST /api/jobs/approvals/{id}/{approve\|reject}` · `POST /api/jobs/tracker/scan` · `GET /api/jobs/export/csv` |
| **Recruiter Outreach & Drafts** | `GET /api/contacts` · `POST /api/contacts/{id}/pitch` · `GET /api/contacts/smtp-status` · `GET /api/contacts/drafts` · `POST /api/contacts/drafts` · `DELETE /api/contacts/drafts/{id}` · `POST /api/contacts/send-email` · `GET /api/contacts/outreach-logs` |
| **Profile & Resume PDF** | `GET /api/profile` · `PUT /api/profile` · `POST /api/profile/resume/upload` |
| **Credentials & SMTP Verify** | `GET /api/credentials` · `PUT /api/credentials` · `POST /api/credentials/smtp/test` |
| **AI Settings & Locations** | `GET /api/settings` · `PUT /api/settings` · `GET /api/settings/ollama/models` · `POST /api/settings/ollama/test` · `POST /api/settings/cloud/test` · `GET /api/settings/locations` |
| **RAG Chat & Tailoring** | `POST /api/ai/chat` · `GET /api/ai/chat/history` · `DELETE /api/ai/chat/history` · `POST /api/ai/cover-letter` · `POST /api/ai/tailor-resume` · `GET /api/ai/tailor-resume/download/{fileName}` · `GET /api/ai/scrape-preview` |

---

## Testing & CI

Every push and pull request to `main` runs automated verification via [`.github/workflows/ci.yml`](.github/workflows/ci.yml):

- **Backend Suite** (25 unit & `@SpringBootTest` MockMvc integration tests covering Dual-JPA H2 compatibility, AES-256-GCM cryptography, profile/QA validation, multipart PDF upload/parsing, SMTP port/format/handshake guards, outreach drafts, AI prompt isolation, and OpenPDF export):
  ```bash
  cd autoapply-backend
  ./mvnw -B test
  ```

- **Frontend Lint & Production Build** (`ESLint` + `Vite 8`):
  ```bash
  cd autoapply-frontend
  npm run lint
  npm run build
  ```

---

## License

Distributed under the MIT License. See [LICENSE](LICENSE).

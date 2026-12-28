# AutoApplyJOB — Autonomous Job Search & Outreach Platform

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Java: 25](https://img.shields.io/badge/Java-25_LTS-orange.svg)](#tech-stack)
[![Spring Boot: 4.2.1](https://img.shields.io/badge/Spring_Boot-4.2.1-brightgreen.svg)](#tech-stack)
[![Spring AI: 2.1.1](https://img.shields.io/badge/Spring_AI-2.1.1-purple.svg)](#tech-stack)
[![React: 19.3.1](https://img.shields.io/badge/React-19.3.1-61dafb.svg)](#tech-stack)

An autonomous, full-stack job search, ATS autofill, AI evaluation, and recruiter outreach platform built on **Java 25 + Spring Boot 4.2.1 + Spring AI 2.1.1 + Polyglot Persistence (PostgreSQL, MySQL, MongoDB, Redis) + Playwright for Java + React 19.3**.

---

## Tech Stack & Purpose-Driven Architecture

Each database and framework is chosen intentionally for its workload ("pick technology as per need"):

| Layer | Technology (Version) | Why It Was Selected |
|---|---|---|
| **Backend Runtime** | Java 25 LTS, Spring Boot `4.2.1` | Virtual Threads (`spring.threads.virtual.enabled=true`) power non-blocking background orchestration and API execution. |
| **AI Orchestration** | Spring AI `2.1.1` | Dynamic runtime switching across **Local Ollama** (`qwen2.5`), **OpenAI / Groq / Custom REST**, **Google Gemini**, **Anthropic Claude**, and **DeepSeek**, plus `PagePdfDocumentReader` for PDF resume ingestion. |
| **Primary OLTP DB** | PostgreSQL 18 (Spring Data JPA `@Primary`) | ACID relational storage for `candidate_profiles`, `candidate_skills`, `qa_vault`, `search_settings`, `job_applications` (with unique URL index & Doubt Queue), and AES-256-GCM encrypted `platform_credentials`. |
| **CRM & Analytics DB** | MySQL 8.4 (Secondary Spring Data JPA) | Dedicated secondary datasource for `recruiter_contacts` (SHA-256 deduplicated), `outreach_email_logs` (SMTP delivery tracking), and `daily_metric_snapshots`. |
| **Document Store** | MongoDB 8.0 (Spring Data MongoDB) | Flexible schema store for parsed `resume_documents` (raw text, page chunks, tailored snapshots), `scraped_job_documents`, `ai_chat_messages`, and `bot_execution_logs`. |
| **Cache & Streaming** | Redis 7.4 (`StringRedisTemplate` / `RedisTemplate`) | O(1) URL deduplication set, daily safety rate-limit counters (`TTL`), 6-hour AI evaluation score cache, resume text cache, and live operation log ring buffer paired with WebSocket & SSE streaming. |
| **Browser & Scraping** | Microsoft Playwright `1.66.1`, Jsoup `1.24.1` | Persistent Edge/Chromium context with anti-bot delays, multi-step Easy Apply autofill, portal status tracking, and rapid LinkedIn Guest API scraping. |
| **PDF & Email** | OpenPDF `4.0.1`, Spring Mail, Apache Commons CSV `1.14.1` | AI-tailored PDF resume export, dynamic SMTP email outreach with resume attachments, and RFC-4180 CSV exports. |
| **Frontend UI** | React `19.3.1`, Vite `8.4.6`, Tailwind CSS `4.3.5`, Recharts `3.11.3`, Lucide `1.96.0` | Dark glassmorphism web dashboard with live SSE operation logs, interactive Recharts pipeline analytics, RAG Assistant Chat, Doubt Queue approvals, and recruiter outreach CRM. |

---

## System Architecture

```mermaid
graph TD
    UI["React 19.3 + Vite 8.4 Dashboard"] -->|REST + SSE / WebSocket| API["Spring Boot 4.2.1 Controllers"]

    subgraph AI["Spring AI 2.1.1 Dual Engine"]
        Factory["DynamicAiClientFactory"]
        Ollama["Local Ollama (qwen2.5)"]
        Cloud["Cloud LLMs (OpenAI / Groq / Gemini / DeepSeek / Claude)"]
        Factory --> Ollama
        Factory --> Cloud
    end

    subgraph Automation["Playwright Automation Engine"]
        Bot["BotOrchestratorService"]
        Crawler["Playwright PlatformCrawler (Indeed / Naukri / LinkedIn)"]
        Autofill["3-Layer FormAutofiller (QA Vault -> Spring AI -> Doubt Queue)"]
        Bot --> Crawler --> Autofill
    end

    subgraph Polyglot["Polyglot Persistence"]
        PG[("PostgreSQL 18 (Primary JPA)")]
        MY[("MySQL 8.4 (CRM & Analytics JPA)")]
        MG[("MongoDB 8.0 (Resumes, JDs, RAG, Logs)")]
        RD[("Redis 7.4 (Safety Cap, Dedup, AI Cache)")]
    end

    API --> AI
    API --> Automation
    API --> Polyglot
    Automation --> AI
    Automation --> Polyglot
```

---

## Repository Structure

```text
AutoApplyJOB/
├── .github/workflows/ci.yml             # CI pipeline (Maven tests + ESLint + Vite build)
├── docker/                              # PostgreSQL & MySQL init scripts
├── docker-compose.yml                   # PostgreSQL 18, MySQL 8.4, MongoDB 8, Redis 7.4, Ollama
├── .env.example                         # Environment variable template
├── autoapply-backend/
│   ├── mvnw / mvnw.cmd                  # Bundled Maven Wrapper (3.10.2)
│   ├── pom.xml                          # Spring Boot 4.2.1 + Spring AI 2.1.1 + Java 25
│   └── src/
│       ├── main/java/com/autoapply/
│       │   ├── ai/                      # DynamicAiClientFactory, Evaluator, RAG Assistant, Form AI
│       │   ├── automation/              # Playwright browser manager, crawlers, autofiller, tracker
│       │   ├── config/                  # Dual JPA (PG/MySQL), Mongo, Redis, WebSocket, CORS/OpenAPI
│       │   ├── domain/
│       │   │   ├── postgres/            # CandidateProfile, SearchSettings, JobApplication, Credentials
│       │   │   ├── mysql/               # RecruiterContact, OutreachEmailLog, DailyMetricSnapshot
│       │   │   └── mongo/               # ResumeDocument, ScrapedJobDocument, BotLogDocument, Chat
│       │   ├── security/                # AES-256-GCM CryptoService
│       │   ├── service/                 # PDF Parser/Tailorer, Contact Extractor, SMTP, Analytics
│       │   └── web/                     # REST Controllers, DTO records, ProblemDetail handler
│       └── test/                        # Unit tests & H2 Dual-JPA + MockMvc integration tests
└── autoapply-frontend/
    ├── package.json                     # React 19.3.1, Vite 8.4.6, Tailwind CSS 4.3.5, Recharts 3.11.3
    └── src/
        ├── api/client.js                # Axios REST client
        ├── hooks/useBotStream.js        # Live SSE log/status subscriber
        ├── components/                  # Sidebar, TopNavbar, MetricCard, StatusBadge, TagChipInput
        └── pages/                       # Dashboard, History, Suggestions, Approvals, Contacts, Settings, Profile, Credentials
```

---

## Quick Start

### 1. Start Databases (Docker)

```bash
cp .env.example .env
docker compose up -d
# Optional: include local Ollama container
docker compose --profile local-ai up -d
```

### 2. Run Backend (Java 25 + Spring Boot)

```bash
cd autoapply-backend
./mvnw spring-boot:run
```

- API Base URL: `http://localhost:8080/api`
- Swagger UI / OpenAPI Docs: `http://localhost:8080/swagger-ui.html`
- Actuator Health: `http://localhost:8080/actuator/health`

If using Playwright Chromium instead of an installed Edge browser:
```bash
./mvnw exec:java -e -D exec.mainClass=com.microsoft.playwright.CLI -D exec.args="install chromium"
```

### 3. Run Frontend (React 19 + Vite)

```bash
cd autoapply-frontend
npm install
npm run dev
```

Open `http://localhost:5173`.

---

## Verification & Testing

- **Backend Tests** (runs unit tests + full Spring Boot context with dual PostgreSQL/MySQL H2 compatibility + MockMvc validation):
  ```bash
  cd autoapply-backend
  ./mvnw test
  ```
- **Frontend Lint & Production Build**:
  ```bash
  cd autoapply-frontend
  npm run lint
  npm run build
  ```

---

## License

Distributed under the MIT License. See [LICENSE](LICENSE).

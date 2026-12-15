# Product Finder App

Product Finder is a product-discovery application with a Java 21 / Spring Boot backend and a React frontend. On startup, the backend seeds its local catalog to 2,500 entries across the eight supported categories. It uses familiar product families and Canadian retailer names, but generated product configurations, model identifiers, inventory, prices, price history, and reviews are synthetic and are not live offers or a verified manufacturer SKU list. All prices and budgets are in Canadian dollars (CAD). 

Feature demonstration videos can be seen in the **Feature-to-implementation mapping** section of the **stage2-report** PDF.

## Requirements

- Java 21
- Node.js 20.19+ and npm
- Docker Desktop
- A DeepSeek API key

The commands below use Windows PowerShell. Run them from the repository root unless a different directory is specified. The Maven wrapper downloads Maven and backend dependencies when needed; a separate Maven installation is not required.

## Install dependencies

From the repository root, install the frontend dependencies and download/build the backend dependencies:

```powershell
Set-Location frontend
npm.cmd ci
Set-Location ..\backend
.\mvnw.cmd -DskipTests package
Set-Location ..
```

The first Maven run downloads the wrapper and dependencies. Docker is needed to run the full backend integration test suite, but `-DskipTests` skips those tests during this initial build.

## Local PostgreSQL

Start PostgreSQL from the repository root:

```powershell
docker compose up -d
docker compose ps
```


**Additional details:**

Compose publishes PostgreSQL only on `127.0.0.1:5432`, persists its data in the `postgres_data` named volume, and reports readiness through `pg_isready`. The local-development defaults are database `product_finder`, user `product_finder`, and password `product_finder_local`. You can override the user and password with `DB_USERNAME` and `DB_PASSWORD` environment variables. These defaults are for local development only.

The backend reads `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` for its connection. `FRONTEND_URL` sets the base URL used when generating public share links (default `http://localhost:5173`); configure it to the address where the React app is reachable by link recipients.


## Setting the DeepSeek API key

Set the DeepSeek API key in the **same PowerShell terminal** that will start the backend or CLI. This prompt hides the key as you enter it:

```powershell
$secureKey = Read-Host "DeepSeek API key" -AsSecureString
$env:DEEPSEEK_API_KEY = [System.Net.NetworkCredential]::new("", $secureKey).Password
Remove-Variable secureKey
```

Environment variables set this way last only for that terminal session. 





**Additional details:**

If you override the database credentials, use matching values for Docker Compose and the backend. An existing PostgreSQL data volume retains its original credentials when environment variables change.

Stop PostgreSQL but keep its data with `docker compose down`. To intentionally remove the database and all persisted local data, run `docker compose down --volumes`.

## Backend

With the database healthy and the DeepSeek key set in this terminal, start the backend from the repository root:

```powershell
Set-Location backend
.\mvnw.cmd spring-boot:run
```

**Additional details:**

Flyway applies database migrations automatically on startup. The backend health endpoint is available at <http://localhost:8080/actuator/health>.





## Frontend

With the backend running, open another terminal at the repository root:

```powershell
Set-Location frontend
npm.cmd run dev
```

Vite serves the frontend at <http://localhost:5173>

### GUI example

1. Open <http://localhost:5173>, create an account with a password of at least 12 characters, and sign in.
2. In the product-search chat, enter a request. Answer any follow-up, review the extracted requirements, and confirm them to search.
3. If a recommendation is returned, review its price and trade-offs, then select **Save product**.
4. Open the product from the saved list. Its saved recommendation offer is a snapshot; select **Find best price** for a fresh comparison. You can also request a summary or add a note.


## CLI

The Java CLI uses the same application services as the REST API and runs instead of the web backend. With PostgreSQL running, set the DeepSeek key in this terminal as described above, then start from the repository root:

Start from the repository root.

```powershell
Set-Location backend
.\mvnw.cmd package
java -jar target\product-finder-0.1.0-SNAPSHOT.jar --app.cli.enabled=true
```

Wait for the `price-agent>` prompt and use `register` or `login` first. The interactive CLI supports chat and requirement confirmation, saving a chat recommendation, buy/wait advice, saved-list add/remove and product details, best prices, review summaries, personal notes, profile settings, and share-link creation. Enter `help` to see all commands; use `clear` or `cls` to clear the terminal screen and `exit` to quit. Windows uses its native `cls` command; other platforms use ANSI escape sequences, so use an ANSI-compatible terminal there. The `share` command prints a frontend link using `app.frontend-url` (default `http://localhost:5173`); viewing that link requires the web backend and React frontend to be running.

### CLI example

At `price-agent>`, enter `register` and follow the username and password prompts, or enter `login` for an existing account. Then:

```text
price-agent> chat
chat> enter what you want here
chat> /confirm
chat> /save
chat> /back
price-agent> add iPhone 16
price-agent> list
```

Answer any follow-up questions before `/confirm`. While requirements await confirmation, each reply ends with `ASSISTANT: /confirm, /cancel, or clarify your requirements`; send a command on its own line, because text mixed with a command (for example `looks good /confirm`) is not run and leaves the chat unchanged. If a recommendation is returned, `/save` adds it to your saved list with the offer that was shown, like **Save product** in the web app; `/buywait` asks for buy-or-wait advice. If `add` returns a suggestion, use `confirm-add <product-id>` with the ID it prints. Use the ID shown by `list` with commands such as `product <product-id>`, `price <product-id>`, `summary <product-id>`, and `note <product-id> Check warranty`.

## Tests and checks

Start from the repository root.

```powershell
Set-Location backend
.\mvnw.cmd test

Set-Location ..\frontend
npm.cmd test
npm.cmd run build
npm.cmd run lint
```

Most backend tests use an in-memory PostgreSQL-compatible H2 database. `PostgresRepositoryIntegrationTests` starts a disposable PostgreSQL 17 Testcontainers instance to verify migrations and repository operations; Docker must be running for this test. The frontend test suite uses Vitest, jsdom, and Testing Library to exercise the primary user flows and alternatives. DeepSeek interactions are tested with controlled HTTP responses.

To verify startup against the actual local PostgreSQL container, start the container as above, then run `.\mvnw.cmd spring-boot:run` from `backend/` and check `http://localhost:8080/actuator/health`.

`.\mvnw.cmd test` also writes a JaCoCo coverage report to `backend/target/site/jacoco/index.html` (and `jacoco.csv`).

## KUMA evaluation

The agent can be evaluated with the KUMA kit in `KUMA-Java/course-demo`. KUMA's harness runs inside Docker and starts the agent as `java -jar my-agent.jar --eval-session`: it sends one JSON line per input on stdin (`id`, `input`, `otlp`), and the agent answers each with one JSON line on stdout (`id`, `output`, `telemetry_export_ok`), keeping the conversation for the whole Case. Diagnostics go to stderr. The entry point is `backend/src/main/java/com/eecs3311/productfinder/eval/`, and the agent profile with its behavioural requirements (BR-01 to BR-16) is `KUMA-Java/course-demo/requirement.md`.

In eval mode a command must be the whole input: `/confirm`, `/cancel`, `/retry` or `/buywait <how urgently you need it>`. Any other text is a shopping request or correction; text mixed with a command is not run as the command and leaves the conversation unchanged.

### 1. Build the agent JAR

From the repository root, build the JAR and copy it to the name the kit expects:

```powershell
Set-Location backend
.\mvnw.cmd package
Copy-Item target\product-finder-0.1.0-SNAPSHOT.jar ..\KUMA-Java\course-demo\my-agent.jar -Force
Set-Location ..
```

Rebuild and copy again after every code change; otherwise preflight and evaluation keep running the old agent.

### 2. Configure

Start PostgreSQL (see **Local PostgreSQL**) and make sure Docker Desktop is running:

```powershell
docker compose up -d
```

In the terminal that will run KUMA, set the DeepSeek key as in **Setting the DeepSeek API key**. For the official evaluation, also set the KUMA key and the number of inputs per Case:

```powershell
$secureKey = Read-Host "KUMA API key" -AsSecureString
$env:KUMA_API_KEY = [System.Net.NetworkCredential]::new("", $secureKey).Password
Remove-Variable secureKey
$env:KUMA_MAX_STEPS = '5'
```

If you changed the Compose database credentials, also set `DB_USERNAME` and `DB_PASSWORD`.

### 3. Run preflight (local check)

Preflight sends inputs you write to the agent in one session and prints whether it answered each one. It makes no hosted Case or Judge calls and uses no KUMA credits (it does call DeepSeek). From `KUMA-Java/course-demo`:

```powershell
Set-Location KUMA-Java\course-demo
$env:PREFLIGHT_INPUTS = '["I need a laptop under $1000 with at least 16 GB of RAM.", "/confirm", "/buywait within a week"]'
powershell -ExecutionPolicy Bypass -File .\run-kuma.ps1 -Mode preflight
```

`run-kuma.ps1` builds the KUMA image with `my-agent.jar`, connects the container to the Compose PostgreSQL (`postgres:5432`), and runs the kit's `preflight.py`. `PREFLIGHT_INPUTS` takes 1 to 10 inputs. A successful run ends with `Preflight: execution PASS; <n> Inputs in one Java session`; PASS means every input was answered in order, so check the replies yourself (see **Results** below). `-ExecutionPolicy Bypass` applies to that one run only and does not change the machine's policy.

### 4. Run the official evaluation

Each run asks KUMA to generate one Case, sends its inputs to the agent, and has the KUMA Judge assess the replies. Run it once per Case until you have the number of completed Cases you need:

```powershell
powershell -ExecutionPolicy Bypass -File .\run-kuma.ps1 -Mode evaluate
```

### Results

Everything is written under `KUMA-Java/course-demo/results/`:

| Path | Contents |
|---|---|
| `run_<id>-case.json` | The generated Case: its title, Strategy Group and inputs |
| `run_<id>.json` | The Judge report: status (`pass`, `issue` or `insufficient_evidence`), issues and per-step verdicts |
| `.kuma/runs/run_<id>/submissions/step-0000.json`, … | The agent's actual reply to each input |



## REST API

### Authentication — `/api/auth`

| Method | Endpoint | Purpose / body |
|---|---|---|
| `GET` | `/api/auth/csrf` | Get a CSRF token. Use the returned `headerName` and token on POST requests. |
| `POST` | `/api/auth/register` | Register with `{"username":"...","password":"..."}` |
| `POST` | `/api/auth/login` | Sign in with the same body format |
| `GET` | `/api/auth/me` | Get the signed-in username |
| `POST` | `/api/auth/logout` | Sign out and invalidate the session |


### Agent chat — `/api/chat`

| Method | Endpoint | Purpose / body |
|---|---|---|
| `GET` | `/api/chat` | Read the current chat flow |
| `POST` | `/api/chat/messages` | Send a message: `{"text":"..."}` |
| `POST` | `/api/chat/confirm` | Confirm requirements and search |
| `POST` | `/api/chat/cancel` | Cancel a pending confirmation |
| `POST` | `/api/chat/retry` | Retry the current search |
| `POST` | `/api/chat/buy-or-wait` | Request advice: `{"urgency":"..."}` |


### Saved products — `/api/saved-list`

| Method | Endpoint | Purpose / body |
|---|---|---|
| `GET` | `/api/saved-list` | Get the current user’s saved products |
| `POST` | `/api/saved-list/items` | Add by name: `{"productName":"iPhone 15"}`. May return a suggestion without adding it. |
| `POST` | `/api/saved-list/items/{productId}` | Confirm and add a suggested product |
| `DELETE` | `/api/saved-list/items/{productId}` | Remove a saved product |
| `PUT` | `/api/saved-list/items/{productId}/note` | Save a note: `{"note":"..."}` |
| `POST` | `/api/saved-list/recommendation` | Save the current recommendation and its displayed offer: `{"productId":...}` |


### Products — `/api/products`

| Method | Endpoint | Purpose |
|---|---|---|
| `GET` | `/api/products/{productId}` | Get saved-product details and its review-trust label |
| `POST` | `/api/products/{productId}/best-price` | Compare current eligible offers using the user’s profile |
| `POST` | `/api/products/{productId}/summary` | Get a cached or generated product-and-review summary |


### Profile — `/api/profile`

| Method | Endpoint | Purpose |
|---|---|---|
| `GET` | `/api/profile` | Read budget, excluded brands and allowed conditions |
| `PUT` | `/api/profile` | Update those preferences |

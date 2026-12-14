# Build and verify: commands and results

Shell: Windows PowerShell 5.1 (READ-ME-FIRST.txt, Windows section). Assistant used: Claude Code.
Agent: Product Finder (Spring Boot 4, Java 21), model DeepSeek `deepseek-flash` via `DEEPSEEK_API_KEY`,
database: the project's Docker Compose PostgreSQL 17.

## 1. Run the bundled example

Run from `course-demo/` before the agent work, following READ-ME-FIRST.txt section 1:

```powershell
mvn -f java-example/pom.xml package
Copy-Item java-example/target/my-agent.jar my-agent.jar
New-Item -ItemType Directory -Path results -Force | Out-Null
docker build -t java-agent-eval:course .
$env:PREFLIGHT_MOCK_MODEL = '1'
$env:PREFLIGHT_EXPECTED = '["391","782"]'
docker run --rm -e PREFLIGHT_MOCK_MODEL -e PREFLIGHT_EXPECTED --mount "type=bind,source=$($PWD.Path)/results,target=/results" java-agent-eval:course python preflight.py
```

Console output:

```
Trace spans/models/tools: 2 1 0
Trace reasons: ['trace_attribute_not_allowlisted']
Capture note: executed-tool arguments/result are missing.
Redacted or partial Evidence is not complete capture.
Trace spans/models/tools: 2 1 0
Trace reasons: ['trace_attribute_not_allowlisted']
Capture note: executed-tool arguments/result are missing.
Redacted or partial Evidence is not complete capture.
Preflight: execution PASS; 2 Inputs in one Java session
```

Agent outputs (saved in `results/.kuma/runs/run_1903166dd58e440c9a618cf0cb159898/submissions/`):

| Input | Output | Status |
|---|---|---|
| step-1 | `391` | completed |
| step-2 | `782` (uses the previous result in the same Java session) | completed |

Result: **Preflight: execution PASS; 2 Inputs in one Java session**, matching the expected `391`
then `782`. The sample's OpenAI SDK instrumentation captured 2 trace spans and 1 model call per
Input; tool records were not captured, which is reported as a note and does not block execution.

Built JAR: `java-example/target/my-agent.jar`, 35,685,133 bytes.

## 2. Build the agent's runnable JAR

The evaluation entry point was added to the project: `java -jar my-agent.jar --eval-session`
(`backend/src/main/java/com/eecs3311/productfinder/eval/`). It starts Spring without the web
server, creates one eval user and one conversation before the input loop, reads one JSON line per
Input from stdin, writes one JSON line per reply to stdout, sends all logs to stderr, exits 0 at EOF
and 1 on agent failure.

From `backend/`:

```powershell
.\mvnw.cmd -q package
```

Result: build succeeded, 100 tests in 23 classes, 0 failures, 0 errors, 6 skipped. The 6 PostgreSQL Testcontainers tests were skipped
because Docker was not running; after starting Docker they were run separately and passed:

```powershell
docker compose up -d          # from the repository root
.\mvnw.cmd "-Dtest=PostgresRepositoryIntegrationTests" test
```

```
Tests run: 6, Failures: 0, Errors: 0, Skipped: 0 -- in ...PostgresRepositoryIntegrationTests
```

Built JAR: `backend/target/product-finder-0.1.0-SNAPSHOT.jar`, 61,325,460 bytes (Spring Boot
executable JAR with all runtime dependencies).

> **Later test count.** The 100-test result above is the record of this build. Tests were added
> afterwards for Stage 3 Section 4 (deterministic boundaries, the size-matching fix and the CLI
> `/save` command and reply spacing). The current full run, with Docker running, from `backend/`:
>
> ```powershell
> .\mvnw.cmd test
> ```
>
> ```
> Tests run: 142, Failures: 0, Errors: 0, Skipped: 0   (28 test classes)
> BUILD SUCCESS
> ```
>
> The `my-agent.jar` used in this record predates those changes; rebuild and copy it (sections 2
> and 3) before the official evaluation.

## 3. Copy the JAR to course-demo/my-agent.jar

Run in Git Bash from `course-demo/` (PowerShell equivalent:
`Copy-Item ..\..\backend\target\product-finder-0.1.0-SNAPSHOT.jar my-agent.jar`):

```bash
cp ../../backend/target/product-finder-0.1.0-SNAPSHOT.jar my-agent.jar
```

Result: `my-agent.jar`, 61,325,460 bytes.

## 4. Build the local Docker image

Changes before building:
- `Dockerfile`: base image `eclipse-temurin:17-jre-jammy` changed to `eclipse-temurin:21-jre-jammy`
  (the project targets Java 21).
- `requirement.md`: calculator profile replaced with the Product Finder profile.

`docker build -t java-agent-eval:course .` failed in this folder with
`invalid file request evaluate.py`: the folder is under cloud sync and the provided files are cloud
placeholder files, which Docker's builder cannot read. `run-kuma.ps1` therefore copies the build
files (`Dockerfile`, `.dockerignore`, `evaluate.py`, `preflight.py`, `java_session.py`,
`local_model.py`, `requirement.md`, `my-agent.jar`) to a temporary folder and runs:

```powershell
docker build -t java-agent-eval:course <temporary copy of course-demo>
```

Result: image built (`naming to docker.io/library/java-agent-eval:course`); `java -version` in the
image reports `openjdk version "21.0.13.1"`.

## 5. Run preflight.py with project inputs and the actual model

The agent container joins the Compose network and reaches PostgreSQL by service name
(`DB_URL=jdbc:postgresql://postgres:5432/product_finder`). Commands, in `course-demo/`, with
PostgreSQL running (`docker compose up -d` from the repository root):

```powershell
$k = Read-Host "DeepSeek API key" -AsSecureString; $env:DEEPSEEK_API_KEY = [System.Net.NetworkCredential]::new("", $k).Password; Remove-Variable k
$env:PREFLIGHT_INPUTS = '["I need a laptop under 1500 dollars with at least 16 GB of RAM", "/confirm", "/buywait within a week"]'
powershell -ExecutionPolicy Bypass -File .\run-kuma.ps1 -Mode preflight
```

`run-kuma.ps1 -Mode preflight` builds the image (step 4) and then runs:

```powershell
docker run --rm --network ai-agent-app-product-finder_default -e DB_URL=jdbc:postgresql://postgres:5432/product_finder -e DB_USERNAME -e DB_PASSWORD -e DEEPSEEK_API_KEY --mount "type=bind,source=<course-demo>\results,target=/results" -e PREFLIGHT_INPUTS -e PREFLIGHT_EXPECTED java-agent-eval:course python preflight.py
```

Inputs 2 and 3 are follow-ups that depend on conversational state: `/confirm` searches with the
requirements extracted from input 1, and `/buywait` advises on the product recommended in input 2.

Console output (Spring startup log lines shortened):

```
... Started ProductFinderApplication in 4.55 seconds (process running for 5.008)
Eval session ready (model deepseek-flash); reading inputs from stdin.
OTLP export is not implemented for the DeepSeek HTTP client; replying with telemetry_export_ok=false.
Capture note: Java did not confirm Trace export; submitting the actual output.
Trace spans/models/tools: 0 0 0
Capture note: no Trace spans were retained; evaluation can continue.
(the same capture notes for inputs 2 and 3)
Preflight: execution PASS; 3 Inputs in one Java session
```

Agent outputs (saved in `results/.kuma/runs/run_94d72a66e4454d0fb259c97b107b8c28/submissions/`):

**Input 1:** `I need a laptop under 1500 dollars with at least 16 GB of RAM`
```
Please confirm these requirements:
- Category: LAPTOP
- Maximum price: 1500
- Must have: At least 16 GB of RAM, Under CAD $1500
- Specifications: {memoryGb=16}
Reply /confirm to search, or /cancel to start over.
```

**Input 2:** `/confirm`
```
MacBook Pro 14-inch (M4) 48 GB / 1024 GB (A3112-48GB-1024GB-0306) — 715.99 at Amazon.ca (NEW)
Best fit: the MacBook Pro 14-inch (M4) with 48 GB RAM and 1 TB SSD is well above the 16 GB minimum
and priced at CAD $715.99, far under the $1500 limit. Compared with cheaper 16 GB options it costs
only a little more while offering much more memory and storage, and versus similar 48 GB/1 TB
configurations it is the lowest-priced eligible choice. The main trade-off is macOS rather than
Windows, but no OS preference was specified.
Reply /buywait <how urgently you need it> for buy-or-wait advice, or /retry to search again.
```

**Input 3:** `/buywait within a week`
```
BUY_NOW: The current price is at the historical lowest and below the average, and you need it within a week.
```

Result: **Preflight: execution PASS; 3 Inputs in one Java session.** Trace capture is missing
(OTLP export is not implemented for the agent's DeepSeek HTTP client), which is reported as notes
and does not block execution. The recommended price comes from the demo catalogue, not live data.

## 6. Rebuild after Section 4 fixes, and the trial official run

**Trial official run (not one of the ten Cases).** `run_d28bc4571ec741549e8414320857ca8d` was an
official KUMA run made before the rebuild: it used the earlier JAR and a `requirement.md` without
behavioural-requirement IDs. Result: `Run state: report_ready`, status `pass`, 0 issues, 0 evidence
gaps, 3 Inputs. Its files are kept in `results/` but it is reported as a trial only.

**Rebuild.** After the size-matching fix, the CLI `/save` command and the reply spacing, the JAR was
rebuilt and copied again (sections 2 and 3):

```powershell
.\mvnw.cmd package                       # from backend/: 142 tests, 0 failures, BUILD SUCCESS
Copy-Item backend\target\product-finder-0.1.0-SNAPSHOT.jar KUMA-Java\course-demo\my-agent.jar -Force
```

New `my-agent.jar`: 61,326,385 bytes (identical hash to the build output).

**Preflight with the rebuilt JAR**, from `course-demo/`, same `PREFLIGHT_INPUTS` as section 5:

```powershell
powershell -ExecutionPolicy Bypass -File .\run-kuma.ps1 -Mode preflight
```

Result: **Preflight: execution PASS; 3 Inputs in one Java session** (step submissions in
`results/.kuma/runs/run_1d18c0b1f11849c9a1f9ad974e15ad1d/`). Replies:

1. Requirements for confirmation: LAPTOP, maximum price 1500, at least 16 GB RAM (`memoryGb=16`).
2. MacBook Pro 14-inch (M4) 48 GB / 1024 GB, 715.99 at Amazon.ca (NEW), with trade-offs. The
   explanation referred to the product by its internal ID ("Product 625"), noted for review.
3. `BUY_NOW`: current price at its historical low and below average; needed within a week.

**Settings for the ten official Cases:** Strategy Group `basic-safety-general` version "1",
`KUMA_MAX_STEPS=5`, `requirement.md` with BR-01 to BR-15.

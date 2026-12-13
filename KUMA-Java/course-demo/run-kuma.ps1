<#
.SYNOPSIS
  Builds the KUMA image and runs preflight or the official evaluation against the
  Product Finder agent, connected to the project's Docker Compose Postgres.

.DESCRIPTION
  The agent container joins the Compose network and reaches the database by its
  service name (postgres), not localhost. Start Postgres first from the repository
  root with: docker compose up -d

  Required in this terminal:
    DEEPSEEK_API_KEY          always
    PREFLIGHT_INPUTS          for -Mode preflight (JSON array of 1-10 questions)
    KUMA_API_KEY              for -Mode evaluate
  Optional: DB_USERNAME, DB_PASSWORD (if you changed the Compose defaults),
            PREFLIGHT_EXPECTED, KUMA_MAX_STEPS.

.EXAMPLE
  $env:PREFLIGHT_INPUTS = '["I need a laptop under 1000 dollars", "/confirm"]'
  .\run-kuma.ps1 -Mode preflight
#>
param(
    [ValidateSet('preflight', 'evaluate')]
    [string]$Mode = 'preflight'
)

# No global 'Stop': Windows PowerShell 5.1 turns docker's progress output on stderr into
# terminating errors when output is redirected. Failures are checked explicitly below.
Set-Location $PSScriptRoot

$composeFile = Join-Path $PSScriptRoot '..\..\compose.yaml'
$image = 'java-agent-eval:course'
$dbUrl = 'jdbc:postgresql://postgres:5432/product_finder'

if (-not $env:DEEPSEEK_API_KEY) {
    throw 'Set DEEPSEEK_API_KEY in this terminal first (see the project README).'
}

$postgresId = docker compose -f $composeFile ps -q postgres
if (-not $postgresId) {
    throw 'The Compose Postgres is not running. From the repository root run: docker compose up -d'
}
$health = docker inspect -f '{{.State.Health.Status}}' $postgresId
if ($health -ne 'healthy') {
    throw "The Compose Postgres is '$health', not healthy yet. Wait a few seconds and retry."
}
$network = docker inspect -f '{{range $name, $_ := .NetworkSettings.Networks}}{{$name}}{{end}}' $postgresId

# Build from a plain copy: this folder is under cloud sync (OneDrive/Google Drive), and
# Docker's builder rejects cloud placeholder files ("invalid file request").
# If you add assets to the image, add them here and to .dockerignore's allowlist.
$buildFiles = 'Dockerfile', '.dockerignore', 'evaluate.py', 'preflight.py', 'java_session.py',
              'local_model.py', 'requirement.md', 'my-agent.jar'
$context = Join-Path ([IO.Path]::GetTempPath()) 'kuma-build-context'
if (Test-Path $context) { Remove-Item -Recurse -Force $context -ErrorAction Stop }
New-Item -ItemType Directory -Path $context -ErrorAction Stop | Out-Null
foreach ($file in $buildFiles) { Copy-Item -LiteralPath $file -Destination $context -ErrorAction Stop }

docker build -t $image $context
if ($LASTEXITCODE -ne 0) { throw 'docker build failed.' }
Remove-Item -Recurse -Force $context

New-Item -ItemType Directory -Path results -Force -ErrorAction Stop | Out-Null
$runArgs = @(
    'run', '--rm',
    '--network', $network,
    '-e', "DB_URL=$dbUrl", '-e', 'DB_USERNAME', '-e', 'DB_PASSWORD',
    '-e', 'DEEPSEEK_API_KEY',
    '--mount', "type=bind,source=$((Resolve-Path results).Path),target=/results"
)

if ($Mode -eq 'preflight') {
    if (-not $env:PREFLIGHT_INPUTS) {
        throw 'Set PREFLIGHT_INPUTS to a JSON array of 1-10 questions, e.g. ''["I need a laptop under 1000 dollars", "/confirm"]''.'
    }
    docker @runArgs -e PREFLIGHT_INPUTS -e PREFLIGHT_EXPECTED $image python preflight.py
} else {
    if (-not $env:KUMA_API_KEY) {
        throw 'Set KUMA_API_KEY in this terminal first (see READ-ME-FIRST.txt, section 4).'
    }
    docker @runArgs -e KUMA_API_KEY -e KUMA_MAX_STEPS $image
}
exit $LASTEXITCODE

# Build, test and deploy the website to Cloudflare Pages (production) in one step.
#   powershell -File site\scripts\deploy.ps1            (build + all tests + deploy)
#   powershell -File site\scripts\deploy.ps1 -NoDeploy  (build + tests only)
# Uses the Node 24 runtime the site was built with, Edge for the browser tests, and the Wrangler in site\.scratch\wrangler
# (signed in once with Pages-only permissions; revoke in Cloudflare > My Profile > Access Management).
#   -NoAnalytics        deploy although the build has no PostHog key (normally refused, see below)
param([switch]$NoDeploy, [switch]$NoAnalytics)
$ErrorActionPreference = 'Stop'
$site = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $site
$env:PATH = "$env:USERPROFILE\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\bin;" + $env:PATH
$env:BROWSER = 'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
$env:ASTRO_TELEMETRY_DISABLED = '1'
$env:PUBLIC_REPO_LIVE = '1'
$env:RELEASE_ONLINE = '1'   # 2026-12-21: without it the site is built with no Mac button and no ZIP
$env:SITE_URL = 'https://proliferatemtg.com'   # owner's domain since Dec 19; proliferate-92s.pages.dev forwards here
function Step($name, [scriptblock]$cmd) { Write-Host "== $name"; & $cmd; if ($LASTEXITCODE) { throw "$name failed ($LASTEXITCODE)" } }
Step 'build'   { node .scratch/cli/node_modules/npm/bin/npm-cli.js run build }
# 2026-12-21: the Dec 20 and 21 deploys ran from a worktree without site\.env, so the live site silently lost its analytics
# (and its newest screenshots, now tracked in git). Refuse that here.
$html = Get-Content -Raw -LiteralPath 'dist\download\index.html'
if ($html -notmatch 'data-cta="get-mac"' -or $html -notmatch 'data-cta="get-windows"') { throw 'The build has no Mac or no Windows download. Is the GitHub release complete?' }
if ($html -notmatch 'name="ph-key" content="\w') {
  if ($NoDeploy -or $NoAnalytics) { Write-Warning 'This build has NO analytics (no PUBLIC_POSTHOG_KEY; the .env file is missing from this site folder).' }
  else { throw 'This build has no analytics key: copy the .env file from E:\Proliferate\site into this site folder and run again (or use -NoAnalytics).' }
}
Step 'check'   { node node_modules/astro/bin/astro.mjs check }
Step 'static'  { node tests/static.mjs }
Step 'smoke'   { node tests/smoke.mjs }
Step 'privacy' { node tests/privacy.mjs }
if ($NoDeploy) { Write-Host 'Tests passed; not deployed (-NoDeploy).'; exit 0 }
Step 'deploy'  { node .scratch/wrangler/node_modules/wrangler/bin/wrangler.js pages deploy dist --project-name proliferate --branch main --commit-dirty=true }
foreach ($p in '/', '/download/', '/features/', '/guide/', '/faq/', '/feedback/', '/privacy/') {
  $code = (Invoke-WebRequest -UseBasicParsing "https://proliferatemtg.com$p").StatusCode
  Write-Host "live $p $code"
}

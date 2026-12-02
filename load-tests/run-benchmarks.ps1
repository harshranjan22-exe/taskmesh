<#
.SYNOPSIS
Reproducible TaskMesh Phase 9 benchmark suite using Docker Compose + k6 + PostgreSQL telemetry.

.DESCRIPTION
Runs three verified benchmark suites against the full TaskMesh Docker Compose stack:
1. Worker scaling benchmark (1, 2, and 4 workers) on 200 TEXT_PROCESSING jobs (delayMs=100)
2. Zero-delay burst throughput benchmark (4 workers, 300 jobs, VUS=15)
3. Worker crash & stale lease failure recovery benchmark (2 workers, docker kill mid-flight)

All numbers are measured directly from k6, RabbitMQ queue APIs, and PostgreSQL timestamps.
#>

$ErrorActionPreference = 'Stop'

$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
$ResultsDir = Join-Path $PSScriptRoot "results"
New-Item -ItemType Directory -Force -Path $ResultsDir | Out-Null

$K6ScriptPath = Join-Path $PSScriptRoot "k6/job-throughput.js"
$NetworkName = "taskmesh-network"
$ApiUrlInternal = "http://frontend"
$ApiUrlHost = "http://localhost:3000"

function Wait-ForWorkersUp {
    param(
        [int]$ExpectedWorkers,
        [string]$HeadersToken
    )
    $headers = @{ Authorization = "Bearer $HeadersToken" }
    for ($i = 0; $i -lt 45; $i++) {
        try {
            $workers = Invoke-RestMethod -Method Get -Uri "$ApiUrlHost/api/v1/workers" -Headers $headers
            $up = @($workers | Where-Object { $_.status -eq "UP" }).Count
            if ($up -ge $ExpectedWorkers) {
                return $up
            }
        } catch {
        }
        Start-Sleep -Seconds 2
    }
    throw "Timed out waiting for $ExpectedWorkers UP workers."
}

function Register-BenchUser {
    param([string]$Prefix)
    $email = "$Prefix-$([guid]::NewGuid().ToString('N').Substring(0,8))@taskmesh.dev"
    $password = "BenchmarkPass123!"
    $regBody = @{ name = "Bench $Prefix"; email = $email; password = $password } | ConvertTo-Json
    $auth = Invoke-RestMethod -Method Post -Uri "$ApiUrlHost/api/v1/auth/register" -ContentType "application/json" -Body $regBody
    return @{
        Email = $email
        Token = $auth.accessToken
        UserId = $auth.user.id
    }
}

function Invoke-K6Burst {
    param(
        [int]$WorkerCount,
        [int]$Iterations,
        [int]$Vus,
        [int]$DelayMs,
        [string]$ScenarioName
    )

    Write-Host "`n=== [$ScenarioName] Scaling workers to $WorkerCount ===" -ForegroundColor Cyan
    Push-Location $RepoRoot
    try {
        docker compose up -d --scale worker=$WorkerCount --wait | Out-Null
    } finally {
        Pop-Location
    }

    $user = Register-BenchUser -Prefix $ScenarioName
    $upWorkers = Wait-ForWorkersUp -ExpectedWorkers $WorkerCount -HeadersToken $user.Token
    Write-Host "Workers UP: $upWorkers"

    $headers = @{ Authorization = "Bearer $($user.Token)" }

    # Start background poller for queue backlog while k6 runs and drains
    $pollerJob = Start-Job -ScriptBlock {
        param($Url, $Token, $FlagPath)
        $h = @{ Authorization = "Bearer $Token" }
        $maxDepth = 0
        $samples = @()
        while (-not (Test-Path $FlagPath)) {
            try {
                $q = Invoke-RestMethod -Method Get -Uri "$Url/api/v1/queues" -Headers $h -TimeoutSec 5
                $depth = ($q | Measure-Object -Property messageCount -Sum).Sum
                if ($depth -gt $maxDepth) { $maxDepth = $depth }
                $samples += [int]$depth
            } catch {
            }
            Start-Sleep -Milliseconds 250
        }
        return [PSCustomObject]@{ MaxQueueDepth = $maxDepth; SampleCount = $samples.Count }
    } -ArgumentList $ApiUrlHost, $user.Token, (Join-Path $ResultsDir "$ScenarioName.stop")

    $stopFlag = Join-Path $ResultsDir "$ScenarioName.stop"
    if (Test-Path $stopFlag) { Remove-Item $stopFlag -Force }

    $k6Script = Get-Content -Raw $K6ScriptPath
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $k6Output = $k6Script | docker run --rm -i --network $NetworkName `
        -e "BASE_URL=$ApiUrlInternal" `
        -e "VUS=$Vus" `
        -e "ITERATIONS=$Iterations" `
        -e "JOB_DELAY_MS=$DelayMs" `
        -e "BATCH_TAG=$ScenarioName" `
        -e "AUTH_TOKEN=$($user.Token)" `
        grafana/k6:latest run - 2>&1 | Out-String
    $k6Exit = $LASTEXITCODE
    $ErrorActionPreference = $prevEap

    if ($k6Exit -ne 0) {
        Write-Warning "k6 exited with code ${k6Exit}:`n$k6Output"
    }

    $k6JsonLine = ($k6Output -split "`n" | Where-Object { $_ -match '\[k6-summary-json\]' } | Select-Object -Last 1)
    if (-not $k6JsonLine) {
        New-Item -ItemType File -Force -Path $stopFlag | Out-Null
        Receive-Job $pollerJob -Wait | Out-Null
        Remove-Job $pollerJob -Force
        throw "k6 did not emit summary JSON for $ScenarioName.`n$k6Output"
    }
    $k6Summary = ($k6JsonLine -replace '^.*\[k6-summary-json\]\s*', '').Trim() | ConvertFrom-Json

    # Wait for all jobs owned by this user to complete
    for ($waitIter = 0; $waitIter -lt 240; $waitIter++) {
        $doneCountRaw = docker exec taskmesh-postgres psql -U taskmesh -d taskmesh -t -A -c "SELECT COUNT(*) FROM jobs WHERE user_id = '$($user.UserId)' AND status = 'COMPLETED';"
        $doneCount = [int]($doneCountRaw.Trim())
        if ($doneCount -ge $Iterations) {
            break
        }
        Start-Sleep -Milliseconds 500
    }

    New-Item -ItemType File -Force -Path $stopFlag | Out-Null
    $queueResult = Receive-Job $pollerJob -Wait
    Remove-Job $pollerJob -Force
    Remove-Item $stopFlag -Force -ErrorAction SilentlyContinue

    $sql = @"
SELECT
    COUNT(*) FILTER (WHERE j.status = 'COMPLETED') AS completed_count,
    COUNT(*) FILTER (WHERE j.status <> 'COMPLETED') AS non_completed_count,
    ROUND(EXTRACT(EPOCH FROM (MAX(j.created_at) - MIN(j.created_at)))::numeric, 3) AS submit_window_sec,
    ROUND(EXTRACT(EPOCH FROM (MAX(j.completed_at) - MIN(j.created_at)))::numeric, 3) AS total_drain_sec,
    ROUND(AVG(EXTRACT(EPOCH FROM (j.completed_at - j.created_at)) * 1000.0)::numeric, 2) AS e2e_avg_ms,
    ROUND((PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY EXTRACT(EPOCH FROM (j.completed_at - j.created_at)) * 1000.0))::numeric, 2) AS e2e_p95_ms,
    ROUND(AVG(a.duration_ms)::numeric, 2) AS worker_exec_avg_ms,
    ROUND((PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY a.duration_ms))::numeric, 2) AS worker_exec_p95_ms
FROM jobs j
LEFT JOIN job_attempts a ON a.job_id = j.id AND a.status = 'SUCCEEDED'
WHERE j.user_id = '$($user.UserId)';
"@

    $pgLine = (docker exec taskmesh-postgres psql -U taskmesh -d taskmesh -t -A -F "|" -c $sql).Trim()
    $parts = $pgLine -split "\|"

    $completedCount = [int]$parts[0]
    $nonCompleted = [int]$parts[1]
    $submitWindowSec = [double]$parts[2]
    $totalDrainSec = [double]$parts[3]
    $e2eAvgMs = [double]$parts[4]
    $e2eP95Ms = [double]$parts[5]
    $workerAvgMs = [double]$parts[6]
    $workerP95Ms = [double]$parts[7]

    $procThroughput = if ($totalDrainSec -gt 0) { [math]::Round($completedCount / $totalDrainSec, 2) } else { 0 }

    return [PSCustomObject]@{
        scenario             = $ScenarioName
        workerReplicas       = $WorkerCount
        vus                  = $Vus
        iterations           = $Iterations
        jobDelayMs           = $DelayMs
        completedCount       = $completedCount
        nonCompletedCount    = $nonCompleted
        k6SubmitReqPerSec    = [math]::Round($k6Summary.httpReqsRate, 2)
        k6HttpFailedRate     = [math]::Round($k6Summary.httpReqFailedRate, 4)
        k6SubmitAvgMs        = [math]::Round($k6Summary.submitAvgMs, 2)
        k6SubmitP95Ms        = [math]::Round($k6Summary.submitP95Ms, 2)
        submitWindowSec      = $submitWindowSec
        totalDrainSec        = $totalDrainSec
        processingJobsPerSec = $procThroughput
        e2eAvgMs             = $e2eAvgMs
        e2eP95Ms             = $e2eP95Ms
        workerExecAvgMs      = $workerAvgMs
        workerExecP95Ms      = $workerP95Ms
        peakQueueDepth       = $queueResult.MaxQueueDepth
    }
}

function Invoke-CrashRecoveryBenchmark {
    Write-Host "`n=== [crash-recovery] Testing worker crash & lease recovery ===" -ForegroundColor Cyan
    Push-Location $RepoRoot
    try {
        docker compose up -d --scale worker=2 --wait | Out-Null
    } finally {
        Pop-Location
    }

    $user = Register-BenchUser -Prefix "recovery"
    Wait-ForWorkersUp -ExpectedWorkers 2 -HeadersToken $user.Token | Out-Null
    $headers = @{ Authorization = "Bearer $($user.Token)" }

    $jobBody = @{
        type     = "TEXT_PROCESSING"
        priority = "HIGH"
        payload  = @{ operation = "UPPERCASE"; text = "crash recovery test"; delayMs = 6000 }
    } | ConvertTo-Json -Depth 5

    $submittedAt = [DateTimeOffset]::UtcNow
    $created = Invoke-RestMethod -Method Post -Uri "$ApiUrlHost/api/v1/jobs" -Headers $headers -ContentType "application/json" -Body $jobBody
    $jobId = $created.id

    $leaseOwner = $null
    for ($i = 0; $i -lt 60; $i++) {
        $loRaw = docker exec taskmesh-postgres psql -U taskmesh -d taskmesh -t -A -c "SELECT COALESCE(lease_owner, '') FROM jobs WHERE id = '$jobId' AND status = 'PROCESSING';"
        $lo = $loRaw.Trim()
        if ($lo) {
            $leaseOwner = $lo
            break
        }
        Start-Sleep -Milliseconds 200
    }
    if (-not $leaseOwner) {
        throw "Job $jobId never entered PROCESSING with a leaseOwner."
    }

    # leaseOwner format is worker-<dockerHostname>-<uuid8>; docker container hostname matches container ID prefix
    $hostToken = ($leaseOwner -split "-")[1]
    $targetContainer = (docker ps --filter "name=taskmesh-worker" --format "{{.Names}}" | Where-Object {
        $cid = (docker inspect --format "{{.Config.Hostname}}" $_).Trim()
        $cid -eq $hostToken
    } | Select-Object -First 1)

    if (-not $targetContainer) {
        throw "Could not map leaseOwner $leaseOwner to a running worker container."
    }

    $killAt = [DateTimeOffset]::UtcNow
    Write-Host "Killing $targetContainer (leaseOwner=$leaseOwner) at $($killAt.ToString('o'))..."
    docker kill $targetContainer | Out-Null

    $recoveredJob = $null
    for ($i = 0; $i -lt 180; $i++) {
        $j = Invoke-RestMethod -Method Get -Uri "$ApiUrlHost/api/v1/jobs/$jobId" -Headers $headers
        if ($j.status -eq "COMPLETED") {
            $recoveredJob = $j
            break
        }
        Start-Sleep -Seconds 1
    }
    $completedAt = [DateTimeOffset]::UtcNow

    if (-not $recoveredJob) {
        throw "Job $jobId did not recover and complete within 180s."
    }

    $attempts = Invoke-RestMethod -Method Get -Uri "$ApiUrlHost/api/v1/jobs/$jobId/attempts" -Headers $headers
    $recoveryDurationSec = [math]::Round(($completedAt - $killAt).TotalSeconds, 2)

    # Restore 2 healthy workers cleanly
    Push-Location $RepoRoot
    try {
        docker compose up -d --scale worker=2 --wait | Out-Null
    } finally {
        Pop-Location
    }

    return [PSCustomObject]@{
        jobId               = $jobId
        killedContainer     = $targetContainer
        initialLeaseOwner   = $leaseOwner
        recoveryWorker      = ($attempts | Where-Object { $_.status -eq "SUCCEEDED" } | Select-Object -First 1).workerId
        attemptCount        = $recoveredJob.attemptCount
        finalStatus         = $recoveredJob.status
        recoveryDurationSec = $recoveryDurationSec
    }
}

Write-Host "Starting TaskMesh Phase 9 Benchmarks..." -ForegroundColor Green

# Raise rate limit temporarily in-process for single-user k6 burst testing,
# then restore production .env defaults cleanly in finally.
$prevRateLimit = $env:RATE_LIMIT_REQUESTS_PER_MINUTE
$env:RATE_LIMIT_REQUESTS_PER_MINUTE = "10000"
Push-Location $RepoRoot
try {
    docker compose up -d --no-deps --force-recreate --wait api | Out-Null

    $scalingResults = @(
        (Invoke-K6Burst -WorkerCount 1 -Iterations 200 -Vus 10 -DelayMs 100 -ScenarioName "scale-1w-delay100ms")
        (Invoke-K6Burst -WorkerCount 2 -Iterations 200 -Vus 10 -DelayMs 100 -ScenarioName "scale-2w-delay100ms")
        (Invoke-K6Burst -WorkerCount 4 -Iterations 200 -Vus 10 -DelayMs 100 -ScenarioName "scale-4w-delay100ms")
    )

    $burstZeroDelay = Invoke-K6Burst -WorkerCount 4 -Iterations 300 -Vus 15 -DelayMs 0 -ScenarioName "burst-4w-delay0ms"
    $crashRecovery = Invoke-CrashRecoveryBenchmark

    $report = [PSCustomObject]@{
        timestampUtc   = [DateTimeOffset]::UtcNow.ToString("o")
        scalingResults = $scalingResults
        burstZeroDelay = $burstZeroDelay
        crashRecovery  = $crashRecovery
    }

    $outFile = Join-Path $ResultsDir "latest-benchmark.json"
    $report | ConvertTo-Json -Depth 6 | Set-Content -Path $outFile -Encoding UTF8
    Write-Host "`nBenchmark complete! Saved to $outFile" -ForegroundColor Green
    $report | ConvertTo-Json -Depth 6 | Write-Output
} finally {
    if ($null -ne $prevRateLimit) {
        $env:RATE_LIMIT_REQUESTS_PER_MINUTE = $prevRateLimit
    } else {
        Remove-Item Env:RATE_LIMIT_REQUESTS_PER_MINUTE -ErrorAction SilentlyContinue
    }
    docker compose up -d --force-recreate --scale worker=2 --wait | Out-Null
    Pop-Location
}

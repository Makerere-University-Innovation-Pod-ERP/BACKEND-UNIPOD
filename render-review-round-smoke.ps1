<#
.SYNOPSIS
Stateful live smoke test for PR #115: accepting an improved version auto-starts the next review round.

.DESCRIPTION
Drives ONE already-prepared brief through the real accept endpoint and checks that a fresh,
empty round is created with the previous settings copied. Everything before the accept is
read-only; the accept itself is irreversible. Run with -DryRun first to verify preconditions.

Credentials are read from environment variables only and are never written to disk:
  UNIPOD_COORDINATOR_EMAIL / UNIPOD_COORDINATOR_PASSWORD   (required)
  UNIPOD_ADMIN_EMAIL / UNIPOD_ADMIN_PASSWORD               (only for the audit-log check)

Prerequisites for the supplied -BriefId:
  - the brief is in RESUBMITTED with an answered improvement request (a revision exists);
  - round 1 review settings exist (mode / reviewsNeeded / dueDate);
  - the brief is visible to the coordinator account.

.PARAMETER BriefId
UUID of the prepared brief. This is the only live data the test mutates.

.PARAMETER DryRun
Only run the read-only preconditions and show the derived values. No accept is sent.

.PARAMETER Force
Skip the interactive 'ACCEPT' confirmation. Use only in automation.

.PARAMETER SkipAuditCheck
Skip the admin-only audit-log assertion (use when no admin credentials are available).

.EXAMPLE
  $env:UNIPOD_COORDINATOR_EMAIL = 'coordinator@example.org'
  $env:UNIPOD_COORDINATOR_PASSWORD = [System.Net.NetworkCredential]::new(
      '', (Read-Host -AsSecureString 'Coordinator password')).Password
  .\render-review-round-smoke.ps1 -BriefId '00000000-0000-0000-0000-000000000000' -DryRun
  .\render-review-round-smoke.ps1 -BriefId '00000000-0000-0000-0000-000000000000'
#>
param(
    [Parameter(Mandatory = $true)][string] $BriefId,
    [string] $BaseUrl = "https://backend-unipod.onrender.com/api",
    [switch] $DryRun,
    [switch] $Force,
    [switch] $SkipAuditCheck,
    [ValidateRange(1, 180)][int] $TimeoutSeconds = 45
)

$ErrorActionPreference = "Stop"
$BaseUrl = $BaseUrl.TrimEnd("/")
Add-Type -AssemblyName System.Net.Http
$HttpClient = [System.Net.Http.HttpClient]::new()
$HttpClient.Timeout = [TimeSpan]::FromSeconds($TimeoutSeconds)

$script:Passed = 0
$script:Failed = 0

function Invoke-Api {
    param(
        [Parameter(Mandatory = $true)][string] $Method,
        [Parameter(Mandatory = $true)][string] $Path,
        [string] $Token,
        [object] $Body
    )

    $uri = "{0}/{1}" -f $BaseUrl, $Path.TrimStart("/")
    $request = [System.Net.Http.HttpRequestMessage]::new(
        [System.Net.Http.HttpMethod]::new($Method),
        $uri
    )
    if ($Token) {
        $request.Headers.Authorization = [System.Net.Http.Headers.AuthenticationHeaderValue]::new("Bearer", $Token)
    }
    if ($null -ne $Body) {
        $json = ConvertTo-Json -InputObject $Body -Compress -Depth 20
        $request.Content = [System.Net.Http.StringContent]::new(
            $json,
            [System.Text.Encoding]::UTF8,
            "application/json"
        )
    }

    $response = $null
    try {
        $response = $HttpClient.SendAsync($request).GetAwaiter().GetResult()
        $raw = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        $parsed = $null
        if ($raw) {
            try { $parsed = ConvertFrom-Json -InputObject $raw } catch { $parsed = $null }
        }
        return [pscustomobject]@{
            StatusCode = [int] $response.StatusCode
            Json       = $parsed
            Raw        = $raw
        }
    }
    catch [System.Management.Automation.MethodInvocationException] {
        $inner = $_.Exception.InnerException
        if ($inner -is [System.Threading.Tasks.TaskCanceledException] -or
            $inner -is [System.Net.Http.HttpRequestException]) {
            throw "Request $Method $Path failed: $($inner.Message)"
        }
        throw
    }
    catch [System.Net.Http.HttpRequestException] {
        throw "Request $Method $Path failed: $($_.Exception.Message)"
    }
    finally {
        $request.Dispose()
        if ($null -ne $response) { $response.Dispose() }
    }
}

function Assert-Check {
    param(
        [Parameter(Mandatory = $true)][string] $Name,
        [Parameter(Mandatory = $true)][bool] $Condition,
        [string] $Detail = ""
    )
    $suffix = if ($Detail) { " - $Detail" } else { "" }
    if ($Condition) {
        $script:Passed++
        Write-Host ("  PASS  {0}{1}" -f $Name, $suffix)
    }
    else {
        $script:Failed++
        Write-Host ("  FAIL  {0}{1}" -f $Name, $suffix) -ForegroundColor Red
    }
}

function Get-EnvCredential {
    param(
        [Parameter(Mandatory = $true)][string] $Prefix,
        [Parameter(Mandatory = $true)][string] $Label
    )
    $email = [Environment]::GetEnvironmentVariable("${Prefix}_EMAIL")
    $password = [Environment]::GetEnvironmentVariable("${Prefix}_PASSWORD")
    if ([string]::IsNullOrWhiteSpace($email) -or [string]::IsNullOrWhiteSpace($password)) {
        throw "Missing $Label credentials. Set ${Prefix}_EMAIL and ${Prefix}_PASSWORD in this shell."
    }
    return @{ email = $email; password = $password }
}

function Login-Api {
    param(
        [Parameter(Mandatory = $true)][hashtable] $Credential,
        [Parameter(Mandatory = $true)][string] $Label
    )
    $response = Invoke-Api -Method POST -Path "/auth/login" -Body $Credential
    if ($response.StatusCode -ne 200 -or -not $response.Json -or -not $response.Json.accessToken) {
        throw "$Label login failed (HTTP $($response.StatusCode)): $($response.Raw)"
    }
    return [string] $response.Json.accessToken
}

function Normalize-Date {
    param($Value)
    if ($null -eq $Value) { return "" }
    return [string] $Value
}

Write-Host ""
Write-Host "Review-round auto-start smoke test (PR #115)" -ForegroundColor Cyan
Write-Host "Target: $BaseUrl"
Write-Host "Brief:  $BriefId"
Write-Host ""

try {
    # --- Credentials ---------------------------------------------------------------
    $coordinator = Get-EnvCredential -Prefix "UNIPOD_COORDINATOR" -Label "Coordinator"
    $coordinatorToken = Login-Api -Credential $coordinator -Label "Coordinator"

    $adminToken = $null
    if (-not $DryRun -and -not $SkipAuditCheck) {
        $admin = Get-EnvCredential -Prefix "UNIPOD_ADMIN" -Label "Administrator"
        $adminToken = Login-Api -Credential $admin -Label "Administrator"
    }

    # --- Read-only preconditions ----------------------------------------------------
    Write-Host "Preconditions (read-only):"

    $case = Invoke-Api -Method GET -Path "/cases/$BriefId" -Token $coordinatorToken
    Assert-Check "Case is readable" ($case.StatusCode -eq 200) "HTTP $($case.StatusCode)"
    if ($case.StatusCode -ne 200) { throw "Cannot read the brief. Check the UUID and coordinator role." }

    $stage = [string] $case.Json.submission.stage
    $caseVersion = [int64] $case.Json.submission.version
    Assert-Check "Brief is RESUBMITTED" ($stage -eq "RESUBMITTED") "stage=$stage"

    $quorumBefore = Invoke-Api -Method GET -Path "/cases/$BriefId/review-quorum" -Token $coordinatorToken
    Assert-Check "Quorum is readable" ($quorumBefore.StatusCode -eq 200) "HTTP $($quorumBefore.StatusCode)"
    $priorRound = [int] $quorumBefore.Json.round
    $priorRequired = [int] $quorumBefore.Json.required
    Assert-Check "A round is configured" ($priorRound -ge 1) "round=$priorRound required=$priorRequired"

    $panelBefore = Invoke-Api -Method GET -Path "/cases/$BriefId/reviewers" -Token $coordinatorToken
    Assert-Check "Panel is readable" ($panelBefore.StatusCode -eq 200) "HTTP $($panelBefore.StatusCode)"
    $priorMode = [string] $panelBefore.Json.mode
    $priorNeeded = [int] $panelBefore.Json.reviewsNeeded
    $priorDueDate = Normalize-Date $panelBefore.Json.dueDate
    $priorReviewers = @($panelBefore.Json.reviewers).Count
    Assert-Check "Panel round matches quorum" ([int] $panelBefore.Json.round -eq $priorRound) "mode=$priorMode needed=$priorNeeded reviewers=$priorReviewers dueDate='$priorDueDate'"

    $history = Invoke-Api -Method GET -Path "/cases/$BriefId/refinement-history" -Token $coordinatorToken
    Assert-Check "Refinement history is readable" ($history.StatusCode -eq 200) "HTTP $($history.StatusCode)"
    $withRevision = @($history.Json.requests | Where-Object { $null -ne $_.revision })
    Assert-Check "An answered improvement request exists" ($withRevision.Count -ge 1) "requests=$($withRevision.Count)"
    if ($withRevision.Count -lt 1) { throw "No revision exists; accept cannot be tested." }
    $latest = $withRevision | Sort-Object { [int] $_.revision.versionNumber } -Descending | Select-Object -First 1
    $revisionId = [int64] $latest.revision.id
    $versionNumber = [int] $latest.revision.versionNumber

    Write-Host ""
    Write-Host ("Derived: caseVersion={0} revisionId={1} versionNumber={2} priorRound={3}" -f `
        $caseVersion, $revisionId, $versionNumber, $priorRound)

    if ($DryRun) {
        Write-Host ""
        Write-Host "Dry run complete - no accept was sent." -ForegroundColor Yellow
        if ($script:Failed -gt 0) { exit 1 } else { exit 0 }
    }

    if ($stage -ne "RESUBMITTED" -or $priorRound -lt 1) {
        throw "Preconditions failed; refusing to send the accept."
    }

    # --- The single state-changing call ---------------------------------------------
    if (-not $Force) {
        Write-Host ""
        $answer = Read-Host "About to ACCEPT revision $revisionId on brief $BriefId (irreversible). Type 'ACCEPT' to continue"
        if ($answer -ne "ACCEPT") {
            Write-Host "Aborted by user; no accept was sent." -ForegroundColor Yellow
            exit 2
        }
    }

    Write-Host ""
    Write-Host "Accepting revision $revisionId ..."
    $accept = Invoke-Api -Method POST `
        -Path "/cases/$BriefId/revisions/$revisionId/accept" `
        -Token $coordinatorToken `
        -Body @{ caseVersion = $caseVersion }

    Assert-Check "Accept returns 200" ($accept.StatusCode -eq 200) "HTTP $($accept.StatusCode)"
    if ($accept.StatusCode -ne 200) { throw "Accept failed: $($accept.Raw)" }
    Assert-Check "Response stage is IN_REVIEW" ([string] $accept.Json.briefStage -eq "IN_REVIEW") "briefStage=$($accept.Json.briefStage)"
    Assert-Check "Response echoes the revision" ([int64] $accept.Json.revisionId -eq $revisionId) "revisionId=$($accept.Json.revisionId)"
    Assert-Check "Response shape is unchanged" (
        @($accept.Json.PSObject.Properties.Name | Sort-Object) -join "," -eq
        "acceptedAt,acceptedBy,briefId,briefStage,revisionId,versionNumber"
    ) "fields=$($accept.Json.PSObject.Properties.Name -join ',')"

    # --- Postconditions: the new round ------------------------------------------------
    Write-Host ""
    Write-Host "Postconditions (read-only):"

    $expectedRound = $priorRound + 1

    $quorumAfter = Invoke-Api -Method GET -Path "/cases/$BriefId/review-quorum" -Token $coordinatorToken
    Assert-Check "Quorum advanced to the next round" ([int] $quorumAfter.Json.round -eq $expectedRound) "round=$($quorumAfter.Json.round) expected=$expectedRound"
    Assert-Check "Required reviews were copied" ([int] $quorumAfter.Json.required -eq $priorRequired) "required=$($quorumAfter.Json.required) expected=$priorRequired"
    Assert-Check "New round has no completed reviews" ([int] $quorumAfter.Json.completed -eq 0) "completed=$($quorumAfter.Json.completed)"
    Assert-Check "New quorum is not met" ([bool] $quorumAfter.Json.met -eq $false) "met=$($quorumAfter.Json.met)"

    $panelAfter = Invoke-Api -Method GET -Path "/cases/$BriefId/reviewers" -Token $coordinatorToken
    Assert-Check "Panel advanced to the next round" ([int] $panelAfter.Json.round -eq $expectedRound) "round=$($panelAfter.Json.round)"
    Assert-Check "Mode was copied" ([string] $panelAfter.Json.mode -eq $priorMode) "mode=$($panelAfter.Json.mode) expected=$priorMode"
    Assert-Check "reviewsNeeded was copied" ([int] $panelAfter.Json.reviewsNeeded -eq $priorNeeded) "reviewsNeeded=$($panelAfter.Json.reviewsNeeded) expected=$priorNeeded"
    Assert-Check "dueDate was copied" ((Normalize-Date $panelAfter.Json.dueDate) -eq $priorDueDate) "dueDate='$(Normalize-Date $panelAfter.Json.dueDate)' expected='$priorDueDate'"
    Assert-Check "Reviewer panel is empty" (@($panelAfter.Json.reviewers).Count -eq 0) "reviewers=$(@($panelAfter.Json.reviewers).Count)"

    $oldReviews = Invoke-Api -Method GET -Path "/cases/$BriefId/reviews?round=$priorRound" -Token $coordinatorToken
    Assert-Check "Previous round is still readable" ($oldReviews.StatusCode -eq 200 -and [int] $oldReviews.Json.round -eq $priorRound) "HTTP $($oldReviews.StatusCode) round=$($oldReviews.Json.round)"

    # --- Audit entry (admin only) ----------------------------------------------------
    if ($adminToken) {
        $audit = Invoke-Api -Method GET `
            -Path "/admin/audit-logs?action=submission.review_round_started&size=100" `
            -Token $adminToken
        Assert-Check "Audit log is readable" ($audit.StatusCode -eq 200) "HTTP $($audit.StatusCode)"
        $entries = @($audit.Json.items | Where-Object {
            $_.action -eq "submission.review_round_started" -and $_.resourceId -eq $BriefId
        })
        Assert-Check "Round-start audit entry was written for this brief" ($entries.Count -ge 1) "entries=$($entries.Count)"
    }
    else {
        Write-Host "  SKIP  Audit-log check (no admin credentials; re-run with UNIPOD_ADMIN_* to cover it)"
    }
}
catch {
    Write-Host ""
    Write-Host "ERROR: $($_.Exception.Message)" -ForegroundColor Red
    $script:Failed++
}

Write-Host ""
Write-Host ("Result: {0} passed, {1} failed" -f $script:Passed, $script:Failed) -ForegroundColor $(if ($script:Failed -eq 0) { "Green" } else { "Red" })
Write-Host ""
if ($script:Failed -eq 0) { exit 0 } else { exit 1 }

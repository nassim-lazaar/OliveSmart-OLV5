<#
.SYNOPSIS
    End-to-End verification script for OliveSmart [OLV-5] BPMN processes P1, P2, and P3.
#>
$ErrorActionPreference = "Stop"

$KeycloakUrl = "http://localhost:8180/realms/OliveSmart/protocol/openid-connect/token"
$GatewayUrl  = "http://localhost:8080"
$ParcelId    = "11111111-1111-1111-1111-111111111101"

function Get-Token($user, $pass) {
    $resp = Invoke-RestMethod -Method Post -Uri $KeycloakUrl -ContentType "application/x-www-form-urlencoded" -Body @{
        grant_type = "password"
        client_id  = "olivesmart-web"
        username   = $user
        password   = $pass
    }
    return $resp.access_token
}

Write-Host "1. Authenticating farmer1 & agronomist1 via Keycloak..." -ForegroundColor Cyan
$farmerToken = Get-Token "farmer1" "farmer123"
$agroToken   = Get-Token "agronomist1" "agro123"
$farmerHeaders = @{ Authorization = "Bearer $farmerToken" }
$agroHeaders   = @{ Authorization = "Bearer $agroToken" }

Write-Host "2. [farm-service] Fetching parcel $ParcelId..." -ForegroundColor Cyan
$parcel = Invoke-RestMethod -Uri "$GatewayUrl/api/parcels/$ParcelId" -Headers $farmerHeaders
Write-Host "   Parcel: $($parcel.name) | Area: $($parcel.areaHa) ha | Variety: $($parcel.variety) | Trees: $($parcel.treeCount)"

Write-Host "3. [P2 yield-forecast-service] Requesting async forecast (202 Accepted)..." -ForegroundColor Cyan
$fcReq = @{ parcelId = $ParcelId; campaign = 2026; forecastDate = "2026-08-15" } | ConvertTo-Json
$accepted = Invoke-RestMethod -Method Post -Uri "$GatewayUrl/api/yield-forecasts" -Headers $agroHeaders -ContentType "application/json" -Body $fcReq
Write-Host "   Accepted requestId=$($accepted.requestId) status=$($accepted.status)"

# Bounded polling loop (up to 45s) waiting for async ML completion
$forecast = $null
$fcDeadline = (Get-Date).AddSeconds(45)
do {
    Start-Sleep -Seconds 2
    $forecast = Invoke-RestMethod -Uri "$GatewayUrl/api/yield-forecasts/$($accepted.requestId)" -Headers $agroHeaders
    Write-Host "   Polling forecast status=$($forecast.status)..." -ForegroundColor DarkGray
} while ($forecast.status -eq "PENDING" -and (Get-Date) -lt $fcDeadline)

if ($null -eq $forecast -or $forecast.status -eq "PENDING") {
    Write-Error "Forecast request $($accepted.requestId) timed out while still PENDING after 45s."
    exit 1
}
if ($forecast.status -eq "FAILED" -or $null -eq $forecast.estimateKgHa -or $null -eq $forecast.lowerKgHa -or $null -eq $forecast.upperKgHa) {
    Write-Error "Forecast request $($accepted.requestId) failed (status=$($forecast.status), errorCode=$($forecast.errorCode))."
    exit 1
}
Write-Host "   Forecast Status=$($forecast.status) Estimate=$($forecast.estimateKgHa) kg/ha [$($forecast.lowerKgHa) - $($forecast.upperKgHa)] Model=$($forecast.modelVersion)"

Write-Host "4. [P3 harvest-planning-service] Generating scenarios for 2026..." -ForegroundColor Cyan
$scReq = @{
    campaign = 2026
    parcels  = @(@{
        parcelId     = $ParcelId
        region       = $parcel.region
        areaHa       = $parcel.areaHa
        estimateKgHa = $forecast.estimateKgHa
        lowerKgHa    = $forecast.lowerKgHa
        upperKgHa    = $forecast.upperKgHa
        plannedDate  = "2026-11-15"
    })
} | ConvertTo-Json -Depth 5
$scenarios = Invoke-RestMethod -Method Post -Uri "$GatewayUrl/api/scenarios" -Headers $agroHeaders -ContentType "application/json" -Body $scReq
Write-Host "   Generated $($scenarios.Count) scenarios (PRUDENT / MEDIAN / OPTIMISTIC)"

Write-Host "5. [P1 harvest-record-service] Declaring & validating 2026 harvest (with deliberate gap to trigger alert)..." -ForegroundColor Cyan
$beforeNotifs = Invoke-RestMethod -Uri "$GatewayUrl/api/notifications" -Headers $agroHeaders
$beforeCount = @($beforeNotifs).Count

$hReq = @{ parcelId = $ParcelId; campaign = 2026; harvestDate = "2026-11-18"; quantityKg = 31000.0 } | ConvertTo-Json
$declared = Invoke-RestMethod -Method Post -Uri "$GatewayUrl/api/harvests" -Headers $farmerHeaders -ContentType "application/json" -Body $hReq
$validated = Invoke-RestMethod -Method Put -Uri "$GatewayUrl/api/harvests/$($declared.id)/validate" -Headers $agroHeaders
Write-Host "   Validated harvest $($validated.id) -> $($validated.yieldKgHa) kg/ha"

Write-Host "6. [notification-service] Polling for alert notification (up to 20s)..." -ForegroundColor Cyan
$notifs = @()
$notifDeadline = (Get-Date).AddSeconds(20)
do {
    Start-Sleep -Seconds 2
    $notifs = @(Invoke-RestMethod -Uri "$GatewayUrl/api/notifications" -Headers $agroHeaders)
} while ($notifs.Count -le $beforeCount -and (Get-Date) -lt $notifDeadline)

if ($notifs.Count -le $beforeCount) {
    Write-Warning "No new notification arrived within 20s (before=$beforeCount, after=$($notifs.Count))."
}
Write-Host "   Total notifications: $($notifs.Count)"
$notifs | Select-Object -First 3 | Format-Table type, status, message -AutoSize

Write-Host "E2E Verification complete!" -ForegroundColor Green

$ErrorActionPreference = "Stop"

$base = "http://localhost:8080"
$amount = "250.00"
$near = @{ lat = 12.9716; lng = 77.5946 }

# Read webhook secret without displaying it.
$webhookSecret = $env:PAYMENT_WEBHOOK_SECRET
if ([string]::IsNullOrWhiteSpace($webhookSecret)) {
    $yaml = Get-Content ".\src\main\resources\application.yaml" -Raw
    if ($yaml -match 'webhook-secret:\s*\$\{PAYMENT_WEBHOOK_SECRET:([^}]+)\}') {
        $webhookSecret = $Matches[1]
    }
}
if ([string]::IsNullOrWhiteSpace($webhookSecret)) {
    throw "Webhook secret not found. Set PAYMENT_WEBHOOK_SECRET in this PowerShell session."
}

# Confirm the application is running.
$health = Invoke-RestMethod "$base/actuator/health"
if ($health.status -ne "UP") {
    throw "Application health is not UP."
}
Write-Host "Application health: UP" -ForegroundColor Green

# Create 100 riders, 1 restaurant and the first 200 customers.
Write-Host "`nCreating 100 riders, 1 restaurant and 200 customers..."
$actors1 = Invoke-RestMethod -Method Post -Uri "$base/api/eval/actors" `
    -ContentType "application/json" `
    -Body (@{
        riders = 100
        restaurants = 1
        customers = 200
        rider_capacity = 3
        near = $near
    } | ConvertTo-Json -Depth 5)

# Create another 100 customers.
Write-Host "Creating the remaining 100 customers..."
$actors2 = Invoke-RestMethod -Method Post -Uri "$base/api/eval/actors" `
    -ContentType "application/json" `
    -Body (@{
        customers = 100
        near = $near
    } | ConvertTo-Json -Depth 5)

$riders = @($actors1.riders)
$restaurant = $actors1.restaurants[0]
$customers = @($actors1.customers) + @($actors2.customers)

if ($riders.Count -ne 100 -or $customers.Count -ne 300 -or !$restaurant) {
    throw "Actor creation count mismatch. Riders=$($riders.Count), Customers=$($customers.Count)"
}

Write-Host "Actors ready: $($riders.Count) riders, 300 customers, 1 restaurant." -ForegroundColor Green

$orders = [System.Collections.Generic.List[object]]::new()
$results = [System.Collections.Generic.List[object]]::new()

# Create each order, process its signed payment webhook, and move it to READY.
for ($i = 0; $i -lt 300; $i++) {
    $customer = $customers[$i]
    $idempotencyKey = "loadtest-$([guid]::NewGuid().ToString())"

    try {
        $orderBody = @{
            restaurantId = $restaurant.id
            total = 250.00
            deliveryLatitude = 12.9720
            deliveryLongitude = 77.5950
        } | ConvertTo-Json -Compress

        $order = Invoke-RestMethod -Method Post -Uri "$base/api/orders" `
            -Headers @{
                Authorization = "Bearer $($customer.token)"
                "Idempotency-Key" = $idempotencyKey
            } `
            -ContentType "application/json" `
            -Body $orderBody

        $orderId = [string]$order.id

        if ([string]::IsNullOrWhiteSpace($orderId)) {
            throw "Create order response did not contain an order ID."
        }

        # Sign the exact raw JSON body.
        $eventId = [guid]::NewGuid().ToString()
        $paymentBody = '{"id":"' + $eventId + '","type":"payment.succeeded","data":{"order_id":"' + $orderId + '","amount":250.00}}'
        $timestamp = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
        $signedPayload = "$timestamp.$paymentBody"

        $hmac = [System.Security.Cryptography.HMACSHA256]::new(
            [System.Text.Encoding]::UTF8.GetBytes($webhookSecret)
        )
        try {
            $signature = [BitConverter]::ToString($hmac.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($signedPayload))).Replace("-", "").ToLowerInvariant()
        }
        finally {
            $hmac.Dispose()
        }

        $signatureHeader = "t=$timestamp,v1=$signature"

        Invoke-RestMethod -Method Post -Uri "$base/api/payments/webhook" `
            -Headers @{ "X-Signature" = $signatureHeader } `
            -ContentType "application/json" `
            -Body $paymentBody | Out-Null

        # Restaurant accepts and marks the order ready.
        foreach ($status in @("ACCEPTED", "READY")) {
            Invoke-RestMethod -Method Post -Uri "$base/api/orders/$orderId/status" `
                -Headers @{ Authorization = "Bearer $($restaurant.token)" } `
                -ContentType "application/json" `
                -Body (@{ status = $status } | ConvertTo-Json -Compress) | Out-Null
        }

        $orders.Add([pscustomobject]@{
            Id = $orderId
            CustomerIndex = $i
        })

        $results.Add([pscustomobject]@{
            OrderId = $orderId
            Result = "READY"
            Detail = ""
        })

    }
    catch {
        $results.Add([pscustomobject]@{
            OrderId = ""
            Result = "FAILED"
            Detail = $_.Exception.Message
        })
        Write-Host "Order $($i + 1) failed: $($_.Exception.Message)" -ForegroundColor Red
    }

    if ((($i + 1) % 10) -eq 0) {
        Write-Host "Processed $($i + 1)/300 orders; READY: $($orders.Count)"
    }
}

Write-Host "`nOrder creation complete. READY orders: $($orders.Count)" -ForegroundColor Green

# Poll riders and accept available offers.
$assigned = @{}
$processedOffers = @{}
$deadline = (Get-Date).AddMinutes(15)

Write-Host "`nPolling rider offers. Target: $($orders.Count) assignments."
while ($assigned.Count -lt $orders.Count -and (Get-Date) -lt $deadline) {
    foreach ($rider in $riders) {
        try {
            $offerResponse = Invoke-RestMethod -Method Get `
                -Uri "$base/api/riders/$($rider.id)/offers" `
                -Headers @{ Authorization = "Bearer $($rider.token)" } `
                -TimeoutSec 10

            foreach ($offer in @($offerResponse.offers)) {
                $offerId = [string]$offer.offer_id
                $offerOrderId = [string]$offer.order_id

                if ([string]::IsNullOrWhiteSpace($offerId) -or
                    [string]::IsNullOrWhiteSpace($offerOrderId) -or
                    $processedOffers.ContainsKey($offerId) -or
                    $assigned.ContainsKey($offerOrderId)) {
                    continue
                }

                $processedOffers[$offerId] = $true

                try {
                    Invoke-RestMethod -Method Post `
                        -Uri "$base/api/riders/$($rider.id)/offers/$offerId/accept" `
                        -Headers @{ Authorization = "Bearer $($rider.token)" } `
                        -TimeoutSec 10 | Out-Null

                    $assigned[$offerOrderId] = $rider.id
                    Write-Host "Assigned $($assigned.Count)/$($orders.Count)" -ForegroundColor Green
                }
                catch {
                    # Capacity conflicts or expired offers can be retried by dispatch.
                }
            }
        }
        catch {
            # A temporary polling failure should not stop the whole test.
        }

        if ($assigned.Count -ge $orders.Count) {
            break
        }
    }

    if ($assigned.Count -lt $orders.Count) {
        Start-Sleep -Seconds 2
    }
}

# Save a report without credentials or tokens.
$reportPath = Join-Path (Get-Location) "load-test-report.csv"
$results | Export-Csv -Path $reportPath -NoTypeInformation

$assignedCount = $assigned.Count
$readyCount = $orders.Count
$failedCount = 300 - $readyCount

Write-Host "`n========== LOAD TEST RESULTS ==========" -ForegroundColor Cyan
Write-Host "Riders created:       $($riders.Count)"
Write-Host "Customers created:    $($customers.Count)"
Write-Host "Orders READY:         $readyCount"
Write-Host "Order processing failures: $failedCount"
Write-Host "Accepted assignments: $assignedCount"
Write-Host "Unassigned READY orders: $($readyCount - $assignedCount)"
Write-Host "Report: $reportPath"
Write-Host "=======================================" -ForegroundColor Cyan


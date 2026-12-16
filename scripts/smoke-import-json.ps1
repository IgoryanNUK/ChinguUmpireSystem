param([string]$BaseUrl = 'http://127.0.0.1:8080/api/v1')
$ErrorActionPreference = 'Stop'
$secret = Read-Host 'Secretary password' -AsSecureString
$credential = [System.Management.Automation.PSCredential]::new('secretary', $secret)
$password = $credential.GetNetworkCredential().Password
try {
    $login = Invoke-RestMethod -Method Post -Uri "$BaseUrl/auth/login" -ContentType 'application/json; charset=utf-8' -Body (@{password=$password} | ConvertTo-Json -Compress)
} finally { Remove-Variable password, credential, secret -ErrorAction SilentlyContinue }
$headers = @{ Authorization = "Bearer $($login.token)" }
function Call($method, $path, $body = $null) {
    $params = @{ Method=$method; Uri="$BaseUrl/$path"; Headers=$headers; ErrorAction='Stop' }
    if ($null -ne $body) {
        $params.ContentType = 'application/json; charset=utf-8'
        $params.Body = [System.Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Depth 10 -Compress))
    }
    $response = Invoke-RestMethod @params
    if ($null -ne $response) { $response | Write-Output }
}
function Check($condition, $message) { if (-not $condition) { throw $message } }
function ExpectStatus($status, $method, $path, $body = $null) {
    try { $null = Call $method $path $body }
    catch {
        if ($null -eq $_.Exception.Response) { throw }
        if ([int]$_.Exception.Response.StatusCode -ne $status) { throw }
        return
    }
    throw "Expected HTTP $status for $method $path"
}
$old = $null
$captured = $false
try {
    $old = (Call Get 'tournaments/active').tournament
    $captured = $true
    $suffix = [guid]::NewGuid().ToString().Substring(0,8)
    $a = Call Post 'tournaments' @{name="IMPORT JSON $suffix";startDate='2026-12-20';activate=$true}
    $p = "tournaments/$($a.id)"
    $r1 = @{lastName='Sample';firstName='First';birthDate='2018-12-21';sex='MALE';technicalRank='GUP_9';declaredWeight=28.125;club='Test Club';coach=@{lastName='Test';firstName='A.';middleName='B.'};disciplines=@('TUL','SPARRING')}
    $r2 = @{lastName='Sample';firstName='Second';birthDate='2018-11-20';sex='FEMALE';technicalRank='BEGINNER';club=' test club ';coach=@{lastName='test';firstName='a.';middleName='b.'};disciplines=@('TUL')}
    $batch = @{athletes=@($r1,$r2)}
    $preview = Call Post "$p/import/preview" $batch
    Check ($preview.valid -eq 2) 'Preview failed'
    Check (@(Call Get "$p/athletes").Count -eq 0) 'Preview wrote athletes'
    Check (@(Call Get "$p/clubs").Count -eq 0) 'Preview wrote clubs'
    $bad=$r2.Clone(); $bad.disciplines=@('SPARRING')
    ExpectStatus 400 Post "$p/import/commit" @{athletes=@($r1,$bad)}
    Check (@(Call Get "$p/athletes").Count -eq 0) 'Invalid batch wrote athletes'
    Check (@(Call Get "$p/clubs").Count -eq 0) 'Invalid batch wrote clubs'
    Check (@(Call Get "$p/coaches").Count -eq 0) 'Invalid batch wrote coaches'
    $dup=$r1.Clone(); $dup.lastName=' SAMPLE '
    ExpectStatus 409 Post "$p/import/commit" @{athletes=@($r1,$dup)}
    $result=Call Post "$p/import/commit" $batch
    Check ($result.committed -and $result.imported.Count -eq 2) 'Commit failed'
    Check (@(Call Get "$p/athletes").Count -eq 2) 'Athlete count mismatch'
    Check (@(Call Get "$p/entries").Count -eq 3) 'Entry count mismatch'
    Check (@(Call Get "$p/clubs").Count -eq 1) 'Club reuse failed'
    Check (@(Call Get "$p/coaches").Count -eq 1) 'Coach reuse failed'
    ExpectStatus 409 Post "$p/import/commit" $batch
    Check (@(Call Get "$p/athletes").Count -eq 2) 'Repeated commit changed count'
    $r3=$r2.Clone(); $r3.firstName='Third'
    $null=Call Post "$p/import/commit" @{athletes=@($r3)}
    Check (@(Call Get "$p/clubs").Count -eq 1) 'Existing club not reused'
    Check (@(Call Get "$p/coaches").Count -eq 1) 'Existing coach not reused'
    $b=Call Post 'tournaments' @{name="IMPORT ISOLATION $suffix";startDate='2026-12-21';activate=$true}
    ExpectStatus 409 Post "$p/import/commit" @{athletes=@($r3)}
    Check (@(Call Get "tournaments/$($b.id)/athletes").Count -eq 0) 'Tournament isolation failed'
    Write-Host 'PASS. JSON preview, batch validation, import, duplicate protection and tournament isolation.'
    Write-Host "Test databases retained: $($a.databaseName), $($b.databaseName)"
} finally {
    try {
        if ($captured) {
            if ($null -ne $old) { $null = Call Post "tournaments/$($old.id)/open" @{} }
            else { $null = Call Post 'tournaments/close' @{} }
        }
    } finally { $null = Call Post 'auth/logout' @{} }
}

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
    $a = Call Post 'tournaments' @{name="REGISTRY A $suffix";startDate='2026-12-20';activate=$true}
    $p = "tournaments/$($a.id)"
    $club = Call Post "$p/clubs" @{name='Test Club';shortName='TC'}
    $club = Call Put "$p/clubs/$($club.id)" @{name='Test Club Updated';shortName='TC';region='Test Region'}
    Check ($club.name -eq 'Test Club Updated') 'Club update failed'
    $coach = Call Post "$p/coaches" @{lastName='Test';firstName='Coach'}
    $coach = Call Put "$p/coaches/$($coach.id)" @{lastName='Test';firstName='Coach Updated'}
    Check ($coach.firstName -eq 'Coach Updated') 'Coach update failed'
    $athleteBody = @{lastName='Test';firstName='Athlete';birthDate='2018-12-21';sex='MALE';technicalRank='BEGINNER';declaredWeight=28.125;clubId=$club.id;coachId=$coach.id}
    $athlete = Call Post "$p/athletes" $athleteBody
    Check ($athlete.age -eq 7) 'Incorrect age on tournament date'
    Check ($athlete.status -eq 'ACTIVE' -and $athlete.medicalStatus -eq 'UNKNOWN') 'Incorrect defaults'
    Check ($athlete.declaredWeight -eq 28.125) 'Incorrect weight'
    Check ($athlete.clubName -eq $club.name -and $athlete.coachName -eq 'Test Coach Updated') 'Representation missing'
    $disc = @(Call Get "$p/disciplines")
    $tul = $disc | Where-Object { $_.code -eq 'TUL' }
    $sparring = $disc | Where-Object { $_.code -eq 'SPARRING' }
    Check ($null -ne $tul -and $null -ne $sparring) 'Disciplines missing'
    $e1 = Call Post "$p/entries" @{athleteId=$athlete.id;disciplineId=$tul.id}
    $e2 = Call Post "$p/entries" @{athleteId=$athlete.id;disciplineId=$sparring.id}
    ExpectStatus 409 Post "$p/entries" @{athleteId=$athlete.id;disciplineId=$tul.id}
    $e1 = Call Put "$p/entries/$($e1.id)" @{status='WITHDRAWN'}
    Check ($e1.status -eq 'WITHDRAWN') 'Entry update failed'
    Check ((Call Get "$p/entries/$($e2.id)").status -eq 'REGISTERED') 'Other discipline was changed'
    $athleteBody.firstName = 'Athlete Updated'
    $athleteBody.medicalStatus = 'ADMITTED'
    $athleteBody.status = 'ACTIVE'
    $athlete = Call Put "$p/athletes/$($athlete.id)" $athleteBody
    Check ($athlete.firstName -eq 'Athlete Updated') 'Athlete update failed'
    Check (@(Call Get "$p/athletes?clubId=$($club.id)").Count -eq 1) 'Club filter failed'
    Check (@(Call Get "$p/entries?athleteId=$($athlete.id)").Count -eq 2) 'Entry filter failed'
    ExpectStatus 409 Delete "$p/clubs/$($club.id)"
    ExpectStatus 409 Delete "$p/coaches/$($coach.id)"
    ExpectStatus 409 Delete "$p/athletes/$($athlete.id)"
    $bad = $athleteBody.Clone(); $bad.birthDate='2026-12-21'
    ExpectStatus 400 Post "$p/athletes" $bad
    $bad = $athleteBody.Clone(); $bad.declaredWeight=28.1234
    ExpectStatus 400 Post "$p/athletes" $bad
    $b = Call Post 'tournaments' @{name="REGISTRY B $suffix";startDate='2026-12-21';copyFromId=$a.id;activate=$true}
    $q = "tournaments/$($b.id)"
    Check (@(Call Get "$q/athletes").Count -eq 0) 'Athletes leaked into copied tournament'
    Check (@(Call Get "$q/clubs").Count -eq 0) 'Clubs leaked into copied tournament'
    Check (@(Call Get "$q/coaches").Count -eq 0) 'Coaches leaked into copied tournament'
    Check (@(Call Get "$q/entries").Count -eq 0) 'Entries leaked into copied tournament'
    ExpectStatus 409 Post "$p/clubs" @{name='Stale request'}
    $null = Call Post "tournaments/$($a.id)/open" @{}
    Check ((Call Get "$p/athletes/$($athlete.id)").firstName -eq 'Athlete Updated') 'Data lost on switching'
    $null = Call Delete "$p/entries/$($e1.id)"
    $null = Call Delete "$p/entries/$($e2.id)"
    $null = Call Delete "$p/athletes/$($athlete.id)"
    $null = Call Delete "$p/coaches/$($coach.id)"
    $null = Call Delete "$p/clubs/$($club.id)"
    ExpectStatus 404 Get "$p/athletes/$($athlete.id)"
    Check (@(Call Get "$p/athletes").Count -eq 0) 'Delete failed'
    Write-Host "PASS. Registry CRUD, validation, references and tournament isolation."
    Write-Host "Test databases retained: $($a.databaseName), $($b.databaseName)"
} finally {
    try {
        if ($captured) {
            if ($null -ne $old) { $null = Call Post "tournaments/$($old.id)/open" @{} }
            else { $null = Call Post 'tournaments/close' @{} }
        }
    } finally { $null = Call Post 'auth/logout' @{} }
}

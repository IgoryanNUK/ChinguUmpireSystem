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
        # Raw JSON is used for nullable UUID arrays to avoid Windows PowerShell serialization quirks.
        if ($body -is [string]) { $json = $body }
        else { $json = ConvertTo-Json -InputObject $body -Depth 10 -Compress }
        $params.Body = [System.Text.Encoding]::UTF8.GetBytes($json)
    }
    Write-Host "[REQUEST] $method $path"
    try {
        $response = Invoke-RestMethod @params
    } catch {
        $failure = $_
        $status = 'NO HTTP STATUS'
        if ($null -ne $failure.Exception.Response) {
            $status = [int]$failure.Exception.Response.StatusCode
        }
        $details = $null
        if ($null -ne $failure.ErrorDetails) {
            $details = $failure.ErrorDetails.Message
        }
        if ([string]::IsNullOrWhiteSpace($details) -and $null -ne $failure.Exception.Response) {
            try {
                $stream = $failure.Exception.Response.GetResponseStream()
                if ($null -ne $stream) {
                    $reader = [System.IO.StreamReader]::new($stream)
                    try { $details = $reader.ReadToEnd() } finally { $reader.Dispose() }
                }
            } catch { }
        }
        if ([string]::IsNullOrWhiteSpace($details)) { $details = $failure.Exception.Message }
        Write-Host "[RESPONSE] HTTP $status $method $path" -ForegroundColor Yellow
        Write-Host "[DETAILS] $details"
        if ($path -match '/brackets/[^/]+/(slots|order)$' -and $null -ne $body) {
            Write-Host "[BODY] $json"
        }
        # Preserve the original HTTP exception for ExpectStatus.
        throw
    }
    if ($null -ne $response) { $response | Write-Output }
}
function Check($condition, $message) { if (-not $condition) { throw $message } }
function ExpectStatus($status, $method, $path, $body = $null) {
    Write-Host "[EXPECT] HTTP $status"
    try { $null = Call $method $path $body }
    catch {
        if ($null -eq $_.Exception.Response) { throw }
        if ([int]$_.Exception.Response.StatusCode -ne $status) {
            Write-Host "[UNEXPECTED] Expected HTTP $status for $method $path" -ForegroundColor Red
            throw
        }
        Write-Host "[OK] Expected HTTP $status received" -ForegroundColor Green
        return
    }
    throw "Expected HTTP $status for $method $path"
}
$old = $null
$captured = $false
function ReadBracket($id) { Call Get "$p/brackets/$id" }
function StartBout($id,$m) {
    Call Post "$p/brackets/$id/matches/$($m.id)/attempts" @{redEntryId=[string]$m.redEntryId;blueEntryId=[string]$m.blueEntryId;parameters=@{roundSeconds=60;rounds=2;breakSeconds=30}}
}
function FinishBout($id,$m,$attempt,$result) {
    Call Post "$p/brackets/$id/matches/$($m.id)/attempts/$($attempt.id)/finish" $result
}
$red=@{outcome='RED_WIN';redScore=3;blueScore=1;decisionType='JUDGES';fought=$true}
try {
    $old=(Call Get 'tournaments/active').tournament; $captured=$true
    $suffix=[guid]::NewGuid().ToString().Substring(0,8)
    $t=Call Post 'tournaments' @{name="MATS $suffix";startDate='2026-12-20';activate=$true}
    $p="tournaments/$($t.id)"
    $tul=(@(Call Get "$p/disciplines") | Where-Object code -eq 'TUL').id
    $rules=@();$athletes=@()
    foreach($age in @(8,9,10,11)) {
        $rules+=@{name="Mat test $age";sex='MALE';ageMin=$age;ageMax=$age;rankMin='GUP_10';rankMax='GUP_10'}
        for($i=1;$i -le 2;$i++) {$athletes+=@{lastName='MatTest';firstName="Age${age}Person$i";birthDate="$([int](2026-$age))-12-20";sex='MALE';technicalRank='GUP_10';club='Test';disciplines=@('TUL')}}
    }
    $null=Call Put "$p/category-rules/$tul" @{rules=$rules}
    Check ((Call Post "$p/import/commit" @{athletes=$athletes}).committed) 'Import failed'
    $g=Call Post "$p/totals/generate"
    $ids=@();foreach($v in $g.total.categories){$cat=$v.category.id;$null=Call Post "$p/categories/$cat/approve" @{};$b=Call Post "$p/categories/$cat/draw" @{};$ids+=[string]$b.bracket.id}
    Check ($ids.Count -eq 4) 'Draw failed'
    $a=Call Post "$p/mats" @{name='Mat 1'};$b=Call Post "$p/mats" @{name='Mat 2'};$c=Call Post "$p/mats" @{name='Mat 3';enabled=$false}
    $x=[string]$a.id;$y=[string]$b.id;$z=[string]$c.id
    Check (@(Call Get "$p/mats").Count -eq 3) 'Mat list failed'
    ExpectStatus 409 Put "$p/brackets/$($ids[0])/assignment" @{matId=$z}
    foreach($i in 0..2){$h=Call Put "$p/brackets/$($ids[$i])/assignment" @{matId=$x};Check ($h.queuePosition -eq ($i+1)) 'Append failed'}
    $h=Call Put "$p/brackets/$($ids[3])/assignment" @{matId=$y}
    Check (@(Call Get "$p/brackets?matId=$x").Count -eq 3) 'Mat filter failed'
    ExpectStatus 400 Get "$p/brackets?matId=$x&assigned=false"
    ExpectStatus 409 Put "$p/mats/$x" @{name='Mat 1';enabled=$false}
    ExpectStatus 409 Put "$p/mats/$x/queue" @{bracketIds=@($ids[0],$ids[0],$ids[2])}
    $q=Call Put "$p/mats/$x/queue" @{bracketIds=@($ids[2],$ids[0],$ids[1])}
    Check ($q.brackets[0].id -eq $ids[2] -and $q.brackets[2].id -eq $ids[1]) 'Queue reorder failed'
    $h=Call Put "$p/brackets/$($ids[2])/assignment" @{matId=$y}
    $q=Call Get "$p/mats/$x/queue";Check ($q.brackets.Count -eq 2 -and $q.brackets[0].queuePosition -eq 1) 'Move/compact failed'
    $v=ReadBracket $ids[0];$m=@($v.matches | Where-Object status -eq 'READY')[0];$attempt=StartBout $ids[0] $m
    ExpectStatus 409 Put "$p/brackets/$($ids[0])/assignment" @{matId=$y}
    ExpectStatus 409 Delete "$p/brackets/$($ids[0])/assignment"
    ExpectStatus 409 Post "$p/brackets/$($ids[0])/submit" @{}
    $v2=ReadBracket $ids[1];$m2=@($v2.matches | Where-Object status -eq 'READY')[0]
    ExpectStatus 409 Post "$p/brackets/$($ids[1])/matches/$($m2.id)/attempts" @{redEntryId=[string]$m2.redEntryId;blueEntryId=[string]$m2.blueEntryId}
    $v3=ReadBracket $ids[3];$m3=@($v3.matches | Where-Object status -eq 'READY')[0];$other=StartBout $ids[3] $m3
    $null=FinishBout $ids[3] $m3 $other $red
    $null=FinishBout $ids[0] $m $attempt $red
    $h=(ReadBracket $ids[0]).bracket;Check ($h.status -eq 'COMPLETED' -and $h.matId -eq $x) 'Completion must retain assignment'
    $h=Call Post "$p/brackets/$($ids[0])/submit" @{};Check ($h.status -eq 'SUBMITTED' -and $null -eq $h.matId -and $null -eq $h.queuePosition) 'Submit failed'
    $sum=Call Get "$p/brackets/$($ids[0])/results";Check ($sum.places.Count -eq 2) 'Submitted results lost'
    ExpectStatus 409 Put "$p/brackets/$($ids[0])/assignment" @{matId=$y}
    $h=Call Post "$p/brackets/$($ids[0])/reopen" @{matId=$y};Check ($h.status -eq 'COMPLETED' -and $h.matId -eq $y) 'Reopen failed'
    $h=Call Post "$p/brackets/$($ids[0])/submit" @{}
    $h=Call Delete "$p/brackets/$($ids[1])/assignment";Check ($h.status -eq 'READY' -and $null -eq $h.matId) 'Recall failed'
    $h=Call Post "$p/brackets/$($ids[2])/cancel" @{};Check ($h.bracket.status -eq 'CANCELLED' -and $null -eq $h.bracket.matId) 'Cancel assignment failed'
    Check (@(Call Get "$p/brackets?assigned=false&status=SUBMITTED").Count -eq 1) 'Unassigned status filter failed'
    $q=Call Get "$p/mats/$y/queue";Check ($q.brackets.Count -eq 1 -and $q.brackets[0].queuePosition -eq 1) 'Final queue compaction failed'
    $null=Call Put "$p/mats/$x" @{name='Mat 1';enabled=$false}
    $second=Call Post 'tournaments' @{name="MATS COPY $suffix";startDate='2026-12-20';copyFromId=$t.id;activate=$true}
    $p2="tournaments/$($second.id)";Check (@(Call Get "$p2/mats").Count -eq 0) 'Mats unexpectedly copied';Check (@(Call Get "$p2/brackets").Count -eq 0) 'Brackets unexpectedly copied'
    ExpectStatus 409 Get "$p/mats"
    Write-Host 'PASS. Mats, queues, assignment, independent matches, recall, submit, reopen, filters and tournament isolation.'
    Write-Host "Test databases retained: $($t.databaseName), $($second.databaseName)"
} finally {
    try { if ($captured) { if ($null -ne $old) { $null=Call Post "tournaments/$($old.id)/open" @{} } else { $null=Call Post 'tournaments/close' @{} } } }
    finally { $null=Call Post 'auth/logout' @{} }
}

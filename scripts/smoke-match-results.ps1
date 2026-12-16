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
function Confirmation($id,$m) {
    $preview=Call Get "$p/brackets/$id/matches/$($m.id)/reset-preview"
    Check (-not $preview.runningBlocked) 'Unexpected running dependency'
    @{acceptedAttemptIds=@($preview.affected | Where-Object {$null -ne $_.acceptedAttemptId} | ForEach-Object {[string]$_.acceptedAttemptId});retireMatchIds=@($preview.affected | Where-Object {$_.retire} | ForEach-Object {[string]$_.matchId});reason='Smoke test correction'}
}
$red=@{outcome='RED_WIN';redScore=3;blueScore=1;decisionType='JUDGES';fought=$true;judges=@(@{judgeNumber=1;vote='RED';redPoints=5;bluePoints=1},@{judgeNumber=2;vote='RED';redPoints=3;bluePoints=1},@{judgeNumber=3;vote='RED';redPoints=2;bluePoints=1},@{judgeNumber=4;vote='BLUE';redPoints=1;bluePoints=4})}
$blue=@{outcome='BLUE_WIN';redScore=1;blueScore=3;decisionType='JUDGES';fought=$true}
$draw=@{outcome='DRAW';redScore=2;blueScore=2;decisionType='JUDGES';fought=$true}
try {
    $old=(Call Get 'tournaments/active').tournament; $captured=$true
    $suffix=[guid]::NewGuid().ToString().Substring(0,8)
    $t=Call Post 'tournaments' @{name="MATCHES $suffix";startDate='2026-12-20';activate=$true}
    $p="tournaments/$($t.id)"
    $tul=(@(Call Get "$p/disciplines") | Where-Object code -eq 'TUL').id
    $rules=@();$athletes=@()
    foreach($n in @(3,5)) {
        $age=$n+6
        $rules+=@{name="Results $n";sex='MALE';ageMin=$age;ageMax=$age;rankMin='GUP_10';rankMax='GUP_10'}
        for($i=1;$i -le $n;$i++) {$athletes+=@{lastName='Result';firstName="Group${n}Person$i";birthDate="$([int](2026-$age))-12-20";sex='MALE';technicalRank='GUP_10';club='Test';disciplines=@('TUL')}}
    }
    $null=Call Put "$p/category-rules/$tul" @{rules=$rules}
    Check ((Call Post "$p/import/commit" @{athletes=$athletes}).committed) 'Import failed'
    $g=Call Post "$p/totals/generate"
    $c=@{};foreach($v in $g.total.categories){$c[$v.category.parameters.name]=$v.category.id}
    $null=Call Put "$p/result-settings" @{resultDetail='DETAILED'}
    foreach($n in @(3,5)){$cat=$c["Results $n"];$null=Call Post "$p/categories/$cat/approve" @{};$b=Call Post "$p/categories/$cat/draw" @{thirdPlaceMatch=$true};if($n -eq 3){$roundId=$b.bracket.id}else{$olympicId=$b.bracket.id}}
    $v=ReadBracket $olympicId
    $root=@($v.matches | Where-Object status -eq 'READY' | Sort-Object number)[0]
    $waiting=@($v.matches | Where-Object status -eq 'WAITING')[0]
    ExpectStatus 409 Post "$p/brackets/$olympicId/matches/$($waiting.id)/attempts" @{}
    $a=StartBout $olympicId $root
    Check ($a.status -eq 'IN_PROGRESS' -and $a.parameters.roundSeconds -eq 60) 'Start or actual parameters failed'
    ExpectStatus 409 Post "$p/brackets/$olympicId/matches/$($root.id)/attempts" @{redEntryId=$root.redEntryId;blueEntryId=$root.blueEntryId}
    $cancel=Call Post "$p/brackets/$olympicId/matches/$($root.id)/attempts/$($a.id)/cancel" @{}
    Check ($cancel.status -eq 'CANCELLED') 'Cancel attempt failed'
    $a=StartBout $olympicId $root
    ExpectStatus 400 Post "$p/brackets/$olympicId/matches/$($root.id)/attempts/$($a.id)/finish" $draw
    $res=FinishBout $olympicId $root $a $red
    Check ($res.accepted -and $res.attemptNumber -eq 2 -and $res.judges.Count -eq 4) 'Result or judge details failed'
    for($i=0;$i -lt 10;$i++){
        $v=ReadBracket $olympicId
        if($v.bracket.status -eq 'COMPLETED'){break}
        $ready=@($v.matches | Where-Object status -eq 'READY' | Sort-Object executionOrder)
        Check ($ready.Count -gt 0) 'Olympic progression stalled'
        $m=$ready[0];$a=StartBout $olympicId $m;$null=FinishBout $olympicId $m $a $red
    }
    $sum=Call Get "$p/brackets/$olympicId/results"
    Check ($sum.status -eq 'COMPLETED' -and $sum.places.Count -eq 4) 'Olympic places missing'
    $confirmation=Confirmation $olympicId $root
    Check ($confirmation.acceptedAttemptIds.Count -gt 1) 'No dependent accepted attempts detected'
    ExpectStatus 409 Post "$p/brackets/$olympicId/matches/$($root.id)/reset" @{acceptedAttemptIds=@();retireMatchIds=@();reason='Wrong confirmation'}
    $corrected=Call Post "$p/brackets/$olympicId/matches/$($root.id)/correct" @{confirmation=$confirmation;result=$blue}
    Check ($corrected.accepted -and $corrected.correctedFromAttemptId -eq $res.id -and $corrected.result.outcome -eq 'BLUE_WIN') 'Correction failed'
    $history=@(Call Get "$p/brackets/$olympicId/matches/$($root.id)/attempts")
    Check ($history.Count -eq 3 -and $history[1].invalidationReason -eq 'Smoke test correction' -and -not $history[1].accepted) 'Result history lost'
    $v=ReadBracket $olympicId
    Check ($v.bracket.status -eq 'IN_PROGRESS' -and @($v.matches | Where-Object status -eq 'READY').Count -gt 0) 'Dependent matches not reopened'
    $confirmation=Confirmation $olympicId $root
    $v=Call Post "$p/brackets/$olympicId/matches/$($root.id)/reset" $confirmation
    Check (($v.matches | Where-Object id -eq $root.id).status -eq 'READY') 'Reset did not reopen root'
    $a=StartBout $olympicId $root;Check ($a.attemptNumber -eq 4) 'Replay lost attempt sequence';$null=FinishBout $olympicId $root $a $red
    $null=Call Put "$p/result-settings" @{resultDetail='BASIC'}
    $v=ReadBracket $roundId
    foreach($m in @($v.matches)){$a=StartBout $roundId $m;$r=FinishBout $roundId $m $a $draw;Check ($r.judges.Count -eq 0) 'BASIC stored judges'}
    $sum=Call Get "$p/brackets/$roundId/results"
    Check ($sum.mainComplete -and $sum.status -eq 'IN_PROGRESS' -and $sum.unresolvedTies.Count -eq 1 -and $sum.standings[0].points -eq 2 -and $sum.standings[0].votes -eq 4) 'Round tie scoring failed'
    $v=Call Post "$p/brackets/$roundId/tiebreak" @{}
    $extra=@($v.matches | Where-Object stage -eq 'TIEBREAK');Check ($extra.Count -eq 3) 'Three-person tiebreak missing'
    $rank=@{};$i=0;foreach($s in $v.slots){$rank[[string]$s.entryId]=$i;$i++}
    foreach($m in $extra){$a=StartBout $roundId $m;if($rank[[string]$m.redEntryId] -lt $rank[[string]$m.blueEntryId]){$r=FinishBout $roundId $m $a $red}else{$r=FinishBout $roundId $m $a $blue};Check ($r.accepted -and $r.judges.Count -eq 0) 'Tiebreak or BASIC failed'}
    $sum=Call Get "$p/brackets/$roundId/results"
    Check ($sum.status -eq 'COMPLETED' -and $sum.places.Count -eq 3 -and $sum.unresolvedTies.Count -eq 0) 'Tiebreak ranking failed'
    $second=Call Post 'tournaments' @{name="MATCHES COPY $suffix";startDate='2026-12-20';copyFromId=$t.id;activate=$true}
    $q="tournaments/$($second.id)";Check (@(Call Get "$q/brackets").Count -eq 0) 'Results copied to another tournament'
    ExpectStatus 409 Get "$p/brackets/$roundId/results"
    Write-Host 'PASS. Match attempts, Olympic progression, votes, correction, replay, round ranking, tiebreak and tournament isolation.'
    Write-Host "Test databases retained: $($t.databaseName), $($second.databaseName)"
} finally {
    try {
        if ($captured) {
            if ($null -ne $old) { $null = Call Post "tournaments/$($old.id)/open" @{} }
            else { $null = Call Post 'tournaments/close' @{} }
        }
    } catch {
        Write-Warning "Could not restore the previous active tournament: $($_.Exception.Message)"
    } finally {
        try { $null = Call Post 'auth/logout' @{} }
        catch { Write-Warning "Could not log out: $($_.Exception.Message)" }
    }
}

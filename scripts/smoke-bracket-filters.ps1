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
try {
    $old = (Call Get 'tournaments/active').tournament
    $captured = $true
    $suffix = [guid]::NewGuid().ToString().Substring(0,8)
    $a = Call Post 'tournaments' @{name="BRACKETS $suffix";startDate='2026-12-20';activate=$true}
    $p = "tournaments/$($a.id)"
    $disc = @(Call Get "$p/disciplines")
    $tul = ($disc | Where-Object code -eq 'TUL').id
    $sparring = ($disc | Where-Object code -eq 'SPARRING').id
    $rules = @(); $athletes=@()
    foreach ($n in @(2,3,4,5,8)) {
        $age=$n+6
        $ageUpper=$age; if ($n -eq 5) { $ageUpper=12 }
        $rules += @{name="Draw $n";sex='MALE';ageMin=$age;ageMax=$ageUpper;rankMin='GUP_10';rankMax='GUP_10'}
        for ($i=1;$i -le $n;$i++) {
            $athletes += @{lastName='Draw';firstName="Group${n}Person$i";birthDate="$([int](2026-$age))-12-20";sex='MALE';technicalRank='GUP_10';club='Test';disciplines=@('TUL')}
        }
    }
    # One athlete outside the rule, manually added to group 5 without renaming it.
    $athletes += @{lastName='Draw';firstName='Exception';birthDate='2015-12-20';sex='MALE';technicalRank='GUP_9';club='Test';disciplines=@('TUL')}
    $rules += @{name='Draw female';sex='FEMALE';ageMin=9;ageMax=9;rankMin='GUP_10';rankMax='GUP_10'}
    $sparRules = @(@{name='Draw sparring';sex='MALE';ageMin=9;ageMax=9;rankMin='GUP_10';rankMax='GUP_10';weightMax=40})
    foreach ($i in @(1,2)) {
        $athletes += @{lastName='Draw';firstName="Female$i";birthDate='2017-12-20';sex='FEMALE';technicalRank='GUP_10';club='Test';disciplines=@('TUL')}
        $athletes += @{lastName='Draw';firstName="Sparring$i";birthDate='2017-12-20';sex='MALE';technicalRank='GUP_10';declaredWeight=30;club='Test';disciplines=@('SPARRING')}
    }
    $null=Call Put "$p/category-rules/$tul" @{rules=$rules}
    $null=Call Put "$p/category-rules/$sparring" @{rules=$sparRules}
    $res=Call Post "$p/import/commit" @{athletes=$athletes}
    Check ($res.committed) 'Import failed'
    $g=Call Post "$p/totals/generate"
    $c=@{};foreach ($v in $g.total.categories) {$c[$v.category.parameters.name]=$v.category.id}
    $c5=$c['Draw 5'];$c3=$c['Draw 3'];$c4=$c['Draw 4'];$c2=$c['Draw 2'];$c8=$c['Draw 8']
    ExpectStatus 409 Post "$p/categories/$c5/draw" @{}
    $exception=@($g.total.unassigned | Where-Object {$_.athlete.firstName -eq 'Exception'})[0]
    $null=Call Put "$p/totals/entries/$($exception.entryId)" @{categoryId=$c5;overrideReason='Chief judge exception'}
    $r5=Call Post "$p/categories/$c5/approve" @{overrideReason='Chief judge exception'}
    ExpectStatus 400 Post "$p/categories/$c5/draw" @{}
    $s=Call Put "$p/bracket-settings" @{thirdPlaceMatch=$true}
    Check ($s.thirdPlaceMatch) 'Settings not saved'
    $v=Call Post "$p/categories/$c5/draw" @{}
    $id=$v.bracket.id;$num=$v.bracket.number
    Check ($v.bracket.categoryRevisionId -eq $r5.id -and $v.bracket.format -eq 'OLYMPIC' -and $v.bracket.categoryName -eq 'Draw 5') 'Revision or format failed'
    Check ($v.slots.Count -eq 8 -and @($v.slots | Where-Object {$null -eq $_.entryId}).Count -eq 2) 'Slot count or BYEs failed'
    Check (@($v.slots | Where-Object entryId -eq $exception.entryId).Count -eq 1) 'Manual exception lost'
    Check (@($v.matches | Where-Object status -eq 'BYE').Count -eq 2 -and @($v.matches | Where-Object stage -eq 'BRONZE').Count -eq 1 -and $v.matches.Count -eq 8) 'Olympic matches failed'
    ExpectStatus 409 Post "$p/categories/$c5/draw" @{}
    # Preserve the positions of null BYE entries and emit canonical UUID strings.
    $ids = [object[]]::new([int]$v.slots.Count)
    for ($i=0; $i -lt $ids.Length; $i++) {
        $value = $v.slots[$i].entryId
        if ($null -eq $value) { $ids[$i] = $null }
        else { $ids[$i] = ([guid]::Parse([string]$value)).ToString('D') }
    }
    $tmp=$ids[0];$ids[0]=$ids[1];$ids[1]=$tmp
    $parts = [string[]]::new($ids.Length)
    for ($i=0; $i -lt $ids.Length; $i++) {
        if ($null -eq $ids[$i]) { $parts[$i] = 'null' }
        else { $parts[$i] = '"' + $ids[$i] + '"' }
    }
    $slotsJson = '{"entryIds":[' + ($parts -join ',') + ']}'
    Write-Host "[BODY] $slotsJson"
    $swap=Call Put "$p/brackets/$id/slots" $slotsJson
    Check ($swap.slots.Count -eq $ids.Length -and $swap.bracket.number -eq $num) 'Swap changed slot count or bracket number'
    for ($i=0; $i -lt $ids.Length; $i++) {
        Check ($ids[$i] -eq $swap.slots[$i].entryId) "Swap failed at position $($i+1)"
    }
    $order=@($v.matches | Sort-Object number -Descending | ForEach-Object {[int]$_.number})
    $orderJson = '{"matchNumbers":[' + ($order -join ',') + ']}'
    $reorder=Call Put "$p/brackets/$id/order" $orderJson
    Check (($reorder.matches | Where-Object number -eq $order[0]).executionOrder -eq 1) 'Order failed'
    $invalidSlotsJson = '{"entryIds":["' + [guid]::NewGuid().ToString('D') + '"]}'
    ExpectStatus 400 Put "$p/brackets/$id/slots" $invalidSlotsJson
    foreach ($n in @(2,3,4,8)) {
        $cat=$c["Draw $n"]
        $null=Call Post "$p/categories/$cat/approve" @{}
        $b=Call Post "$p/categories/$cat/draw" @{thirdPlaceMatch=$false}
        if ($n -eq 3 -or $n -eq 4) {
            Check ($b.bracket.format -eq 'ROUND' -and $b.matches.Count -eq ($n*($n-1)/2) -and -not $b.bracket.thirdPlaceMatch) 'Round format failed'
            Check (@($b.matches | Where-Object status -eq 'READY').Count -eq $b.matches.Count) 'Round not ready'
        } else {
            Check ($b.bracket.format -eq 'OLYMPIC' -and $b.matches.Count -eq ($n-1) -and -not $b.bracket.thirdPlaceMatch) 'Olympic no-bronze format failed'
        }
    }
    foreach ($name in @('Draw female','Draw sparring')) {
        $cat=$c[$name]
        Check ($null -ne $cat) "Missing category $name"
        $null=Call Post "$p/categories/$cat/approve" @{}
        $null=Call Post "$p/categories/$cat/draw" @{thirdPlaceMatch=$false}
    }
    Check (@(Call Get "$p/brackets").Count -eq 7) 'Default list count incorrect'
    $maleTul=@(Call Get "$p/brackets`?ageMin=8&ageMax=9&sex=MALE&disciplineId=$tul")
    Check ($maleTul.Count -eq 2) 'Combined age, sex, discipline filter failed'
    Check (@($maleTul | Where-Object {$_.sex -eq 'MALE' -and $_.ageMin -ge 8 -and $_.ageMax -le 9}).Count -eq 2) 'Header filters or age/sex fields failed'
    $female=@(Call Get "$p/brackets`?sex=FEMALE")
    Check ($female.Count -eq 1 -and $female[0].categoryName -eq 'Draw female') 'Female filter failed'
    $spar=@(Call Get "$p/brackets`?disciplineId=$sparring")
    Check ($spar.Count -eq 1 -and $spar[0].categoryName -eq 'Draw sparring') 'Discipline filter failed'
    $rounds=@(Call Get "$p/brackets`?format=ROUND&status=READY")
    Check ($rounds.Count -eq 2 -and @($rounds | Where-Object format -eq 'ROUND').Count -eq 2) 'Format or status filter failed'
    Check (@(Call Get "$p/brackets`?status=COMPLETED").Count -eq 0) 'Completed filter failed'
    $overlap=@(Call Get "$p/brackets`?ageMin=12&ageMax=12")
    Check ($overlap.Count -eq 1 -and $overlap[0].id -eq $id -and $overlap[0].ageMin -eq 11 -and $overlap[0].ageMax -eq 12) 'Age overlap filter failed'
    Check (@(Call Get "$p/brackets`?ageMin=12").Count -eq 2) 'Minimum-only age filter failed'
    Check (@(Call Get "$p/brackets`?ageMax=8").Count -eq 1) 'Maximum-only age filter failed'
    ExpectStatus 400 Get "$p/brackets`?ageMin=12&ageMax=8"
    ExpectStatus 400 Get "$p/brackets`?ageMin=-1"
    ExpectStatus 400 Get "$p/brackets`?sex=INVALID"
    ExpectStatus 400 Get "$p/brackets`?status=INVALID"
    ExpectStatus 400 Get "$p/brackets`?format=INVALID"
    # Change approval after drawing: old bracket stays intact, but is stale and cannot be edited.
    $params=@{name='Changed category';sex='MALE';ageMin=11;ageMax=11;rankMin='GUP_10';rankMax='GUP_10'}
    $null=Call Put "$p/categories/$c5" @{disciplineId=$tul;parameters=$params;overrideReason='Chief judge exception'}
    $stale=Call Get "$p/brackets/$id"
    Check (-not $stale.bracket.currentRevision -and $stale.bracket.categoryName -eq 'Draw 5') 'Old bracket snapshot changed'
    $staleList=@(Call Get "$p/brackets`?ageMin=12&ageMax=12")
    Check ($staleList.Count -eq 1 -and $staleList[0].id -eq $id -and -not $staleList[0].currentRevision) 'Age filter incorrectly used current category instead of revision'

    ExpectStatus 409 Put "$p/brackets/$id/order" $orderJson
    $cancel=Call Post "$p/brackets/$id/cancel" @{}
    Check ($cancel.bracket.status -eq 'CANCELLED' -and $cancel.slots.Count -eq 8) 'Cancel did not retain history'
    $newRev=Call Post "$p/categories/$c5/approve" @{overrideReason='Chief judge exception'}
    $new=Call Post "$p/categories/$c5/draw" @{thirdPlaceMatch=$false}
    Check ($new.bracket.number -gt $num -and $new.bracket.categoryRevisionId -eq $newRev.id) 'Redraw reused number or old revision'
    $active=@(Call Get "$p/brackets?categoryId=$c5");$history=@(Call Get "$p/brackets?categoryId=$c5&includeCancelled=true")
    Check ($active.Count -eq 1 -and $history.Count -eq 2) 'History filter failed'
    $cancelled=@(Call Get "$p/brackets`?status=CANCELLED&ageMin=12&ageMax=12")
    Check ($cancelled.Count -eq 1 -and $cancelled[0].id -eq $id) 'Explicit cancelled status filter failed'
    Check (@(Call Get "$p/brackets`?ageMin=12&ageMax=12").Count -eq 0) 'Default filter included cancelled or changed snapshot'
    $archivedAge=@(Call Get "$p/brackets`?ageMin=12&ageMax=12&includeCancelled=true")
    Check ($archivedAge.Count -eq 1 -and $archivedAge[0].id -eq $id) 'History age filter failed'

    $second=Call Post 'tournaments' @{name="BRACKETS COPY $suffix";startDate='2026-12-20';copyFromId=$a.id;activate=$true}
    $q="tournaments/$($second.id)"
    Check (@(Call Get "$q/brackets").Count -eq 0) 'Brackets copied to another tournament'
    Check ((Call Get "$q/bracket-settings").thirdPlaceMatch) 'Tournament default not copied'
    ExpectStatus 409 Get "$p/brackets/$id"
    Write-Host 'PASS. Bracket filters, revision snapshots, history and stage 6 regression.'
    Write-Host "Test databases retained: $($a.databaseName), $($second.databaseName)"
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

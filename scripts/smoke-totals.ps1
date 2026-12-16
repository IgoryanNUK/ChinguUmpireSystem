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
    $a = Call Post 'tournaments' @{name="TOTALS $suffix";startDate='2026-12-20';activate=$true}
    $p = "tournaments/$($a.id)"
    $disc = @(Call Get "$p/disciplines")
    $tul = ($disc | Where-Object code -eq 'TUL').id
    $spar = ($disc | Where-Object code -eq 'SPARRING').id
    $bout = Call Post "$p/bout-rules/$spar" @{name='90 seconds';parameters=@{roundCount=1;roundDurationSeconds=90;breakDurationSeconds=30}}
    $lo = @{name='Up to 23';sex='MALE';ageMin=8;ageMax=9;rankMin='GUP_10';rankMax='GUP_10';weightMax=23;boutRulesId=$bout.id}
    $hi = @{name='Up to 26';sex='MALE';ageMin=8;ageMax=9;rankMin='GUP_10';rankMax='GUP_10';weightMin=23;weightMax=26;boutRulesId=$bout.id}
    $tr = @{name='Tul beginners';sex='MALE';ageMin=8;ageMax=9;rankMin='GUP_10';rankMax='GUP_10'}
    $null=Call Put "$p/category-rules/$spar" @{rules=@($lo,$hi)}
    $null=Call Put "$p/category-rules/$tul" @{rules=@($tr)}
    $r1=@{lastName='Sample';firstName='First';birthDate='2018-12-20';sex='MALE';technicalRank='BEGINNER';declaredWeight=23;club='Test';disciplines=@('TUL','SPARRING')}
    $r2=$r1.Clone();$r2.firstName='Second';$r2.declaredWeight=24
    $res=Call Post "$p/import/commit" @{athletes=@($r1,$r2)}
    Check ($res.committed) 'Import failed'
    $g=Call Post "$p/totals/generate"
    Check ($g.createdCategories -eq 3 -and $g.assignedEntries -eq 4) 'Initial generation failed'
    $low=@($g.total.categories | Where-Object {$_.category.parameters.name -eq 'Up to 23'})[0]
    $high=@($g.total.categories | Where-Object {$_.category.parameters.name -eq 'Up to 26'})[0]
    $tcat=@($g.total.categories | Where-Object {$_.category.disciplineId -eq $tul})[0]
    $lid=$low.category.id;$hid=$high.category.id;$tid=$tcat.category.id
    $e1=$low.members[0].entryId;$e2=$high.members[0].entryId
    $original=$low.members[0].originalRuleId
    Check ($low.single -and $high.single) 'Singleton flags missing'
    $repeat=Call Post "$p/totals/generate"
    Check ($repeat.createdCategories -eq 0 -and $repeat.assignedEntries -eq 0) 'Generation is not repeat-safe'
    ExpectStatus 409 Post "$p/categories/$lid/approve" @{}
    ExpectStatus 400 Put "$p/totals/entries/$e1" @{categoryId=$tid}
    ExpectStatus 409 Put "$p/totals/entries/$e1" @{categoryId=$hid}
    ExpectStatus 409 Post "$p/categories/$hid/merge" @{sourceCategoryIds=@($lid)}
    $unchanged=Call Get "$p/categories/$lid"
    Check ($unchanged.members.Count -eq 1 -and -not $unchanged.category.archived) 'Failed merge changed source'
    $trev=Call Post "$p/categories/$tid/approve" @{}
    $wide=$lo.Clone();$wide.name='Combined';$wide.weightMax=26
    $merged=Call Post "$p/categories/$hid/merge" @{sourceCategoryIds=@($lid);parameters=$wide}
    Check ($merged.members.Count -eq 2) 'Merge failed'
    $archived=Call Get "$p/categories/$lid"
    Check ($archived.category.archived -and $archived.members.Count -eq 0) 'Source not archived'
    $m=@($merged.members | Where-Object entryId -eq $e1)[0]
    Check ($m.originalRuleId -eq $original -and $m.assignmentType -eq 'MANUAL') 'Original rule lost'
    $rev1=Call Post "$p/categories/$hid/approve" @{}
    Check ($rev1.revisionNumber -eq 1 -and $rev1.members.Count -eq 2 -and $rev1.parameters.boutParameters.roundDurationSeconds -eq 90) 'Revision snapshot failed'
    $again=Call Post "$p/categories/$hid/approve" @{}
    Check ($again.id -eq $rev1.id) 'Approval should be repeat-safe'
    $custom=Call Post "$p/categories" @{disciplineId=$spar;parameters=$hi}
    $cid=$custom.category.id
    $null=Call Put "$p/totals/entries/$e1" @{categoryId=$cid;overrideReason='Approved exceptional transfer'}
    $after=Call Get "$p/categories/$hid"
    Check (-not $after.approved -and $after.members.Count -eq 1) 'Approval not invalidated'
    $custom=Call Get "$p/categories/$cid"
    Check ($custom.members[0].warnings -contains 'WEIGHT_MISMATCH') 'Mismatch warning missing'
    $null=Call Put "$p/totals/entries/$e1" @{categoryId=$null}
    $gen=Call Post "$p/totals/generate"
    Check ($gen.assignedEntries -eq 0 -and @($gen.total.unassigned | Where-Object entryId -eq $e1).Count -eq 1) 'Manual unassignment overwritten'
    $null=Call Put "$p/totals/entries/$e1" @{categoryId=$hid}
    $rev2=Call Post "$p/categories/$hid/approve" @{}
    Check ($rev2.revisionNumber -eq 2 -and $rev2.id -ne $rev1.id) 'Reapproval failed'
    $revs=@(Call Get "$p/categories/$hid/revisions")
    Check ($revs.Count -eq 2 -and $revs[0].members.Count -eq 2 -and $revs[0].id -eq $rev1.id) 'Revision history lost'
    # New imports must not silently enter an approved or manually edited category.
    $r3=$r1.Clone();$r3.firstName='Third';$r3.disciplines=@('SPARRING')
    $null=Call Post "$p/import/commit" @{athletes=@($r3)}
    $gen=Call Post "$p/totals/generate"
    Check ($gen.assignedEntries -eq 0 -and $gen.skippedEntryIds.Count -eq 1) 'Approved category modified by generation'
    $tcheck=Call Get "$p/categories/$tid"
    Check ($tcheck.category.approvedRevisionId -eq $trev.id) 'Independent approval lost'
    # A name correction leaves approval intact, an effective weight change invalidates only sparring.
    $ath=@(Call Get "$p/athletes" | Where-Object firstName -eq 'First')[0]
    $update=@{lastName=$ath.lastName;firstName='Corrected';middleName=$ath.middleName;birthDate=$ath.birthDate;sex=$ath.sex;technicalRank=$ath.technicalRank;sportRank=$ath.sportRank;declaredWeight=$ath.declaredWeight;measuredWeight=$ath.measuredWeight;clubId=$ath.clubId;coachId=$ath.coachId;medicalStatus=$ath.medicalStatus;status=$ath.status}
    $null=Call Put "$p/athletes/$($ath.id)" $update
    Check ((Call Get "$p/categories/$hid").category.approvedRevisionId -eq $rev2.id) 'Name change invalidated approval'
    $update.measuredWeight=24
    $null=Call Put "$p/athletes/$($ath.id)" $update
    Check (-not (Call Get "$p/categories/$hid").approved) 'Weighing did not invalidate approval'
    Check ((Call Get "$p/categories/$tid").category.approvedRevisionId -eq $trev.id) 'Weighing invalidated tul'
    $b=Call Post 'tournaments' @{name="TOTALS COPY $suffix";startDate='2026-12-21';copyFromId=$a.id;activate=$true}
    ExpectStatus 409 Get "$p/totals"
    $bt=Call Get "tournaments/$($b.id)/totals"
    Check ($bt.categories.Count -eq 0 -and $bt.unassigned.Count -eq 0) 'Totals copied to new tournament'
    Write-Host 'PASS. Totals, manual transfer, merge, revisions, safe regeneration and tournament isolation.'
    Write-Host "Test databases retained: $($a.databaseName), $($b.databaseName)"
} finally {
    try {
        if ($captured) {
            if ($null -ne $old) { $null = Call Post "tournaments/$($old.id)/open" @{} }
            else { $null = Call Post 'tournaments/close' @{} }
        }
    } finally { $null = Call Post 'auth/logout' @{} }
}

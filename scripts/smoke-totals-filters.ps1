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
    $a = Call Post 'tournaments' @{name="TOTAL FILTER $suffix";startDate='2026-12-20';activate=$true}
    $p = "tournaments/$($a.id)"
    $disc = @(Call Get "$p/disciplines")
    $tul = ($disc | Where-Object code -eq 'TUL').id
    $spar = ($disc | Where-Object code -eq 'SPARRING').id
    $young = @{name='Young boys';sex='MALE';ageMin=8;ageMax=9;rankMin='GUP_10';rankMax='GUP_10'}
    $older = $young.Clone();$older.name='Older boys';$older.ageMin=12;$older.ageMax=13
    $girls = $young.Clone();$girls.name='Young girls';$girls.sex='FEMALE'
    $sparRule = $young.Clone();$sparRule.name='Young sparring';$sparRule.weightMax=30
    $null=Call Put "$p/category-rules/$tul" @{rules=@($young,$older,$girls)}
    $null=Call Put "$p/category-rules/$spar" @{rules=@($sparRule)}
    $r1=@{lastName='Filter';firstName='YoungOne';birthDate='2018-12-20';sex='MALE';technicalRank='GUP_10';declaredWeight=24;club='Test';disciplines=@('TUL','SPARRING')}
    $r2=$r1.Clone();$r2.firstName='YoungTwo';$r2.birthDate='2017-12-20'
    $r3=$r1.Clone();$r3.firstName='OlderOne';$r3.birthDate='2014-12-20';$r3.disciplines=@('TUL')
    $r4=$r3.Clone();$r4.firstName='OlderTwo';$r4.birthDate='2013-12-20'
    $r5=$r1.Clone();$r5.firstName='Girl';$r5.sex='FEMALE';$r5.disciplines=@('TUL')
    $r6=$r3.Clone();$r6.firstName='Absent'
    $r7=$r3.Clone();$r7.firstName='NoRule';$r7.technicalRank='GUP_8'
    $res=Call Post "$p/import/commit" @{athletes=@($r1,$r2,$r3,$r4,$r5,$r6,$r7)}
    Check ($res.committed) 'Import failed'
    $absent=@(Call Get "$p/athletes" | Where-Object firstName -eq 'Absent')[0]
    $absentEntry=@(Call Get "$p/entries?athleteId=$($absent.id)")[0]
    $null=Call Put "$p/entries/$($absentEntry.id)" @{status='NO_SHOW'}
    $before=Call Get "$p/totals?ageMin=12&ageMax=13"
    Check ($before.categories.Count -eq 0 -and $before.unassigned.Count -eq 3 -and $before.excluded.Count -eq 1) 'Filtered initial state failed'
    $scope="ageMin=8&ageMax=9&disciplineId=$tul&sex=MALE"
    # Both ages share a rule; selecting just age 8 must not assign age 9.
    $one=Call Post "$p/totals/generate?ageMin=8&ageMax=8&disciplineId=$tul&sex=MALE"
    Check ($one.createdCategories -eq 1 -and $one.assignedEntries -eq 1 -and $one.total.categories[0].members.Count -eq 1) 'Single-age scope expanded to whole rule'
    $g=Call Post "$p/totals/generate?$scope"
    Check ($g.createdCategories -eq 0 -and $g.assignedEntries -eq 1 -and $g.total.categories.Count -eq 1 -and $g.total.unassigned.Count -eq 0 -and $g.total.excluded.Count -eq 0) 'Combined generation filter failed'
    $id=$g.total.categories[0].category.id
    $all=Call Get "$p/totals"
    Check ($all.categories.Count -eq 1 -and $all.unassigned.Count -eq 6 -and $all.excluded.Count -eq 1) 'Out-of-scope entries changed'
    $changed=$young.Clone();$changed.name='Manual young category'
    $null=Call Put "$p/categories/$id" @{disciplineId=$tul;parameters=$changed}
    $rev=Call Post "$p/categories/$id/approve" @{}
    $olderGen=Call Post "$p/totals/generate?ageMin=12&ageMax=13"
    Check ($olderGen.createdCategories -eq 1 -and $olderGen.assignedEntries -eq 2 -and $olderGen.total.categories.Count -eq 1 -and $olderGen.total.unassigned.Count -eq 1 -and $olderGen.total.excluded.Count -eq 1) 'Older scope failed'
    $olderId=$olderGen.total.categories[0].category.id
    $preserved=Call Get "$p/categories/$id"
    Check ($preserved.category.approvedRevisionId -eq $rev.id -and $preserved.category.parameters.name -eq 'Manual young category' -and $preserved.members.Count -eq 2) 'Young category was modified'
    $g=Call Post "$p/totals/generate?$scope"
    Check ($g.createdCategories -eq 0 -and $g.assignedEntries -eq 0) 'Scoped repeat not safe'
    $female=Call Post "$p/totals/generate?sex=FEMALE"
    Check ($female.assignedEntries -eq 1 -and $female.total.categories.Count -eq 1) 'Sex-only filter failed'
    $s=Call Post "$p/totals/generate?disciplineId=$spar"
    Check ($s.assignedEntries -eq 2 -and $s.total.categories.Count -eq 1) 'Existing discipline filter failed'
    $wide=$young.Clone();$wide.name='Cross-age category';$wide.ageMax=13
    $merged=Call Post "$p/categories/$id/merge" @{sourceCategoryIds=@($olderId);parameters=$wide}
    Check ($merged.members.Count -eq 4) 'Cross-age merge failed'
    foreach ($range in @('ageMin=8&ageMax=9','ageMin=12&ageMax=13')) {
        $v=Call Get "$p/totals?$range&disciplineId=$tul&sex=MALE"
        Check ($v.categories.Count -eq 1 -and $v.categories[0].category.id -eq $id -and $v.categories[0].members.Count -eq 4) 'Cross-age category clipped or missing'
    }
    $arch=Call Get "$p/totals?ageMin=12&ageMax=13&includeArchived=true"
    Check ($arch.categories.Count -eq 2) 'Archived filter failed'
    ExpectStatus 400 Post "$p/totals/generate?ageMin=13&ageMax=12"
    ExpectStatus 400 Get "$p/totals?ageMax=-1"
    ExpectStatus 400 Get "$p/totals?sex=UNKNOWN"
    $remaining=Call Post "$p/totals/generate"
    Check ($remaining.assignedEntries -eq 0 -and $remaining.total.categories.Count -eq 3) 'Unfiltered compatibility failed'
    Write-Host 'PASS. Scoped totals, generation isolation, approval preservation and whole cross-age categories.'
    Write-Host "Test database retained: $($a.databaseName)"
} finally {
    try {
        if ($captured) {
            if ($null -ne $old) { $null = Call Post "tournaments/$($old.id)/open" @{} }
            else { $null = Call Post 'tournaments/close' @{} }
        }
    } finally { $null = Call Post 'auth/logout' @{} }
}

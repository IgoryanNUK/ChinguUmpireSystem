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
    $a = Call Post 'tournaments' @{name="RULES $suffix";startDate='2026-12-20';activate=$true}
    $p = "tournaments/$($a.id)"
    $disc = @(Call Get "$p/disciplines")
    $tul = ($disc | Where-Object code -eq 'TUL').id
    $spar = ($disc | Where-Object code -eq 'SPARRING').id
    $bout = Call Post "$p/bout-rules/$spar" @{name='90 seconds';parameters=@{roundCount=1;roundDurationSeconds=90}}
    $lo = @{name='Up to 23';sex='MALE';ageMin=8;ageMax=9;rankMin='GUP_10';rankMax='GUP_10';weightMax=23;boutRulesId=$bout.id}
    $hi = @{name='Up to 26';sex='MALE';ageMin=8;ageMax=9;rankMin='GUP_10';rankMax='GUP_10';weightMin=23;weightMax=26;boutRulesId=$bout.id}
    $tr = @{name='Tul beginners';sex='MALE';ageMin=8;ageMax=9;rankMin='GUP_10';rankMax='GUP_10'}
    $saved = @(Call Put "$p/category-rules/$spar" @{rules=@($lo,$hi)})
    Check ($saved.Count -eq 2) 'Rule save failed'
    $null=Call Put "$p/category-rules/$tul" @{rules=@($tr)}
    $bad=$hi.Clone();$bad.weightMin=22
    ExpectStatus 409 Put "$p/category-rules/$spar" @{rules=@($lo,$bad)}
    $after=@(Call Get "${p}/category-rules?disciplineId=${spar}")
    Check ($after.Count -eq 2 -and $after[0].id -eq $saved[0].id) 'Invalid replacement modified rules'
    $r1=@{lastName='Sample';firstName='First';birthDate='2018-12-20';sex='MALE';technicalRank='BEGINNER';declaredWeight=23;club='Test';disciplines=@('TUL','SPARRING')}
    $r2=$r1.Clone();$r2.firstName='Second';$r2.declaredWeight=23.001
    $r3=$r1.Clone();$r3.firstName='Third';$r3.birthDate='2018-12-21';$r3.disciplines=@('TUL')
    $result=Call Post "$p/import/commit" @{athletes=@($r1,$r2,$r3)}
    Check ($result.committed) 'Import failed'
    $preview=Call Get "$p/distribution/preview"
    Check ($preview.totalEntries -eq 5 -and $preview.assigned -eq 4 -and $preview.singleCategories -eq 2) 'Distribution count mismatch'
    Check ($preview.unassigned.Count -eq 1 -and $preview.unassigned[0].reason -eq 'NO_MATCH') 'Missing category warning'
    $low=@($preview.categories | Where-Object {$_.rule.name -eq 'Up to 23'})
    Check ($low.Count -eq 1 -and $low[0].members[0].athlete.firstName -eq 'First') 'Inclusive boundary failed'
    # Control weighing overrides the declared weight without mutating that declaration.
    $person=@(Call Get "$p/athletes" | Where-Object firstName -eq 'First')[0]
    $update=@{lastName=$person.lastName;firstName=$person.firstName;middleName=$person.middleName;birthDate=$person.birthDate;sex=$person.sex;technicalRank=$person.technicalRank;sportRank=$person.sportRank;declaredWeight=$person.declaredWeight;measuredWeight=24;clubId=$person.clubId;coachId=$person.coachId;medicalStatus=$person.medicalStatus;status=$person.status}
    $null=Call Put "$p/athletes/$($person.id)" $update
    $preview=Call Get "$p/distribution/preview?disciplineId=$spar"
    Check ($preview.assigned -eq 2 -and $preview.categories.Count -eq 1 -and $preview.singleCategories -eq 0) 'Measured weight not used'
    $new=@(Call Put "$p/category-rules/$spar" @{rules=@($lo,$hi)})
    $all=@(Call Get "${p}/category-rules?disciplineId=${spar}&includeRetired=true")
    Check ($all.Count -eq 4 -and @($all | Where-Object enabled).Count -eq 2) 'Rule history not retained'
    Check ($new[0].id -ne $saved[0].id) 'Rule ID was reused'
    $b=Call Post 'tournaments' @{name="RULES COPY $suffix";startDate='2026-12-21';copyFromId=$a.id;activate=$true}
    $bp="tournaments/$($b.id)"
    ExpectStatus 409 Get "$p/distribution/preview"
    $copied=@(Call Get "${bp}/category-rules?includeRetired=true")
    $copiedBout=@(Call Get "$bp/bout-rules")
    Check ($copied.Count -eq 3 -and $copiedBout.Count -eq 1) 'Configuration copy failed'
    Check ($copiedBout[0].id -ne $bout.id -and @($copied | Where-Object {$_.boutRulesId -eq $copiedBout[0].id}).Count -eq 2) 'Copied links invalid'
    Check (@(Call Get "$bp/athletes").Count -eq 0) 'Athletes were copied'
    Write-Host 'PASS. Rules, overlap validation, distribution, measured weight, history and tournament copy.'
    Write-Host "Test databases retained: $($a.databaseName), $($b.databaseName)"
} finally {
    try {
        if ($captured) {
            if ($null -ne $old) { $null = Call Post "tournaments/$($old.id)/open" @{} }
            else { $null = Call Post 'tournaments/close' @{} }
        }
    } finally { $null = Call Post 'auth/logout' @{} }
}

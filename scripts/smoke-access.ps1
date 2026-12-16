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

$old=$null
$captured=$false
$adminHeaders=$headers
function UseToken($session) { $script:headers=@{Authorization="Bearer $($session.token)"} }
function UseAdmin { $script:headers=$adminHeaders }
function CodeLogin($code,$replace=$false) { Call Post 'auth/code-login' @{code=$code;replaceExisting=$replace} }
function CreateGrant($role,$mat=$null) {
    $body=@{role=$role;label="Smoke $role";validHours=2}
    if($null -ne $mat){$body.matId=[string]$mat}
    Call Post "$p/access-grants" $body
}
try {
    $old=(Call Get 'tournaments/active').tournament; $captured=$true
    $suffix=[guid]::NewGuid().ToString().Substring(0,8)
    $t=Call Post 'tournaments' @{name="ACCESS $suffix";startDate='2026-12-20';activate=$true}
    $p="tournaments/$($t.id)"
    Check ((Call Get 'auth/me').role -eq 'SECRETARY') 'Secretary identity failed'
    $tul=(@(Call Get "$p/disciplines") | Where-Object code -eq 'TUL').id
    $rules=@();$athletes=@()
    foreach($age in @(8,9,10)) {
        $rules+=@{name="Access test $age";sex='MALE';ageMin=$age;ageMax=$age;rankMin='GUP_10';rankMax='GUP_10'}
        for($i=1;$i -le 2;$i++) {$athletes+=@{lastName='AccessTest';firstName="Age${age}Person$i";birthDate="$([int](2026-$age))-12-20";sex='MALE';technicalRank='GUP_10';club='Test';disciplines=@('TUL')}}
    }
    $null=Call Put "$p/category-rules/$tul" @{rules=$rules}
    Check ((Call Post "$p/import/commit" @{athletes=$athletes}).committed) 'Import failed'
    $g=Call Post "$p/totals/generate"
    $catIds=@($g.total.categories | ForEach-Object {[string]$_.category.id})
    Check ($catIds.Count -eq 3) 'Category generation failed'
    $a=Call Post "$p/mats" @{name='Mat 1'};$b=Call Post "$p/mats" @{name='Mat 2'};$off=Call Post "$p/mats" @{name='Mat 3';enabled=$false}
    $x=[string]$a.id;$y=[string]$b.id;$z=[string]$off.id
    ExpectStatus 400 Post "$p/access-grants" @{role='ARBITER';matId=$z}
    ExpectStatus 400 Post "$p/access-grants" @{role='SECRETARY'}
    $gc=CreateGrant 'CHIEF_JUDGE';$ga=CreateGrant 'ARBITER' $x;$gb=CreateGrant 'ARBITER' $y
    foreach($issued in @($gc,$ga,$gb)){Check (($issued.code -is [string]) -and ($issued.code -cmatch '^[0-9]{6}$')) 'Code must be six ASCII digits'}
    Check (@(@($gc.code,$ga.code,$gb.code) | Select-Object -Unique).Count -eq 3) 'Duplicate issued codes'
    $grants=@(Call Get "$p/access-grants")
    Check ($grants.Count -eq 3) 'Grant count failed'
    foreach($grant in $grants){Check ($null -eq $grant.code -and $null -eq $grant.codeHash) 'Secret returned by grant listing'}
    $chief=CodeLogin $gc.code;UseToken $chief
    Check ((Call Get 'auth/me').role -eq 'CHIEF_JUDGE') 'Chief identity failed'
    Check (@(Call Get "$p/athletes").Count -eq 6) 'Chief registry read failed'
    ExpectStatus 403 Post "$p/athletes" @{}
    ExpectStatus 403 Post "$p/access-grants" @{role='CHIEF_JUDGE'}
    ExpectStatus 403 Post 'tournaments/close' @{}
    $ids=@();foreach($cat in $catIds){$null=Call Post "$p/categories/$cat/approve" @{};$view=Call Post "$p/categories/$cat/draw" @{};$ids+=[string]$view.bracket.id}
    $null=Call Put "$p/brackets/$($ids[0])/assignment" @{matId=$x}
    $null=Call Put "$p/brackets/$($ids[1])/assignment" @{matId=$y}
    Check (@(Call Get "$p/brackets").Count -eq 3) 'Chief bracket access failed'
    ExpectStatus 409 Post 'auth/code-login' @{code=$gc.code}
    $chief2=CodeLogin $gc.code $true
    ExpectStatus 401 Get 'auth/me'
    UseToken $chief2;Check ((Call Get 'auth/me').role -eq 'CHIEF_JUDGE') 'Chief takeover failed'
    UseAdmin
    $arbA=CodeLogin $ga.code;$arbB=CodeLogin $gb.code
    Check ($arbA.matId -eq $x -and $arbB.matId -eq $y) 'Mat binding failed'
    Check ((Call Get "$p/mats/$x").controllerConnected) 'Mat controller not shown'
    UseToken $arbA
    Check ((Call Get 'auth/me').role -eq 'ARBITER') 'Arbiter identity failed'
    Check ((Call Get 'tournaments/active').tournament.id -eq $t.id) 'Active tournament lookup failed'
    $own=@(Call Get "$p/brackets");Check ($own.Count -eq 1 -and $own[0].id -eq $ids[0]) 'Unfiltered bracket list leaked another mat'
    ExpectStatus 403 Get "$p/brackets?matId=$y"
    ExpectStatus 403 Get "$p/brackets?assigned=false"
    ExpectStatus 403 Get "$p/brackets/$($ids[1])"
    ExpectStatus 403 Get "$p/brackets/$($ids[2])"
    ExpectStatus 403 Get "$p/brackets/$($ids[1])/results"
    ExpectStatus 403 Get "$p/mats/$y/queue"
    ExpectStatus 403 Put "$p/mats/$y/queue" @{bracketIds=@($ids[1])}
    ExpectStatus 403 Put "$p/brackets/$($ids[0])/assignment" @{matId=$y}
    ExpectStatus 403 Get "$p/totals"
    ExpectStatus 403 Get "$p/athletes"
    ExpectStatus 403 Post "$p/categories/$($catIds[0])/draw" @{}
    $null=Call Get "$p/result-settings"
    $null=Call Get "$p/disciplines"
    $q=Call Get "$p/mats/$x/queue";Check ($q.brackets.Count -eq 1) 'Own queue failed'
    $ownView=Call Get "$p/brackets/$($ids[0])"
    $ownMatch=@($ownView.matches | Where-Object status -eq 'READY')[0]
    $ownStart=@{redEntryId=[string]$ownMatch.redEntryId;blueEntryId=[string]$ownMatch.blueEntryId;parameters=@{roundSeconds=60;rounds=1;breakSeconds=0}}
    ExpectStatus 403 Post "$p/brackets/$($ids[1])/matches/$($ownMatch.id)/attempts" $ownStart
    $attempt=Call Post "$p/brackets/$($ids[0])/matches/$($ownMatch.id)/attempts" $ownStart
    UseAdmin
    ExpectStatus 409 Post "$p/brackets/$($ids[0])/matches/$($ownMatch.id)/attempts/$($attempt.id)/finish" @{outcome='RED_WIN';redScore=3;blueScore=1;decisionType='JUDGES';fought=$true}
    ExpectStatus 409 Post "$p/mats/$x/control" @{}
    UseToken $arbA
    ExpectStatus 409 Post 'auth/code-login' @{code=$ga.code}
    $arbA2=CodeLogin $ga.code $true
    ExpectStatus 401 Get 'auth/me'
    UseToken $arbA2
    Check ((Call Get "$p/brackets/$($ids[0])").bracket.status -eq 'IN_PROGRESS') 'Takeover changed active bout'
    $result=@{outcome='RED_WIN';redScore=3;blueScore=1;decisionType='JUDGES';fought=$true}
    $null=Call Post "$p/brackets/$($ids[0])/matches/$($ownMatch.id)/attempts/$($attempt.id)/finish" $result
    $submitted=Call Post "$p/brackets/$($ids[0])/submit" @{}
    Check ($submitted.status -eq 'SUBMITTED') 'Arbiter submit failed'
    ExpectStatus 403 Get "$p/brackets/$($ids[0])"
    UseToken $arbB;Check ((Call Get 'auth/me').matId -eq $y) 'Other arbiter was disconnected by takeover'
    UseAdmin
    $null=Call Put "$p/brackets/$($ids[1])/assignment" @{matId=$x}
    UseToken $arbB;ExpectStatus 403 Get "$p/brackets/$($ids[1])"
    UseToken $arbA2;Check (@(Call Get "$p/brackets").Count -eq 1) 'New assignment did not follow access scope'
    UseAdmin
    $control=Call Post "$p/mats/$x/control" @{replaceExisting=$true}
    Check ($control.role -eq 'SECRETARY') 'Secretary control failed'
    UseToken $arbA2;ExpectStatus 401 Get 'auth/me'
    ExpectStatus 409 Post 'auth/code-login' @{code=$ga.code;replaceExisting=$true}
    UseToken $chief2;ExpectStatus 403 Post "$p/mats/$x/control" @{replaceExisting=$true}
    UseAdmin; $null=Call Delete "$p/mats/$x/control"
    $arbA2=CodeLogin $ga.code
    $null=Call Delete "$p/access-grants/$($ga.grant.id)"
    UseToken $arbA2;ExpectStatus 401 Get 'auth/me'
    ExpectStatus 401 Post 'auth/code-login' @{code=$ga.code}
    UseToken $arbB;$null=Call Post 'auth/logout' @{};ExpectStatus 401 Get 'auth/me'
    $arbB2=CodeLogin $gb.code
    UseAdmin;Check ((Call Get "$p/mats/$y").controllerConnected) 'Relogin did not acquire mat'
    $null=Call Put "$p/mats/$y" @{name='Mat 2';enabled=$false}
    $null=Call Put "$p/mats/$y" @{name='Mat 2';enabled=$true}
    UseToken $arbB2;ExpectStatus 401 Get 'auth/me'
    $arbB3=CodeLogin $gb.code
    UseAdmin
    $other=Call Post 'tournaments' @{name="ACCESS other $suffix";startDate='2026-12-20';activate=$true}
    UseToken $arbB3;ExpectStatus 401 Get 'auth/me'
    ExpectStatus 401 Post 'auth/code-login' @{code=$gb.code}
    UseAdmin; $null=Call Post "tournaments/$($t.id)/open" @{}
    UseToken $chief2;ExpectStatus 401 Get 'auth/me'
    UseToken $arbB3;ExpectStatus 401 Get 'auth/me'
    UseAdmin; $control=Call Post "$p/mats/$x/control" @{}
    Check ($control.role -eq 'SECRETARY') 'Secretary session must be reusable in new activation'
    $null=Call Delete "$p/mats/$x/control"
    $new=CodeLogin $gb.code;UseToken $new;Check ((Call Get 'auth/me').matId -eq $y) 'Valid grant should work after reopen' 
    $null=Call Post 'auth/logout' @{}
    UseAdmin
    Write-Host 'PASS. Roles, grants, scoped brackets and matches, takeover, revocation, logout and tournament isolation.' -ForegroundColor Green
    Write-Host "Test databases retained: $($t.id), $($other.id)"
} finally {
    UseAdmin
    try { if($captured){if($null -ne $old){$null=Call Post "tournaments/$($old.id)/open" @{}}else{$null=Call Post 'tournaments/close' @{}}} }
    finally { $null=Call Post 'auth/logout' @{} }
}

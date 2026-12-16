param([Parameter(Mandatory=$true)][guid]$TournamentId,
      [string]$BaseUrl = 'http://127.0.0.1:8080/api/v1',
      [switch]$ReplaceExisting)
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
try {
    $active=(Call Get 'tournaments/active').tournament
    if ($null -eq $active -or [string]$active.id -ne [string]$TournamentId) { throw 'Target tournament must be active' }
    $p="tournaments/$TournamentId"
    $configPath=Join-Path $PSScriptRoot '../config/fbi352-2026-category-rules.json'
    $config=Get-Content -LiteralPath $configPath -Raw -Encoding UTF8 | ConvertFrom-Json
    $disc=@(Call Get "$p/disciplines")
    $tul=($disc | Where-Object code -eq 'TUL').id
    $spar=($disc | Where-Object code -eq 'SPARRING').id
    if (-not $tul -or -not $spar) { throw 'Required disciplines not found' }
    if (-not $ReplaceExisting -and @(Call Get "$p/category-rules").Count -gt 0) { throw 'Active rules exist; use -ReplaceExisting only if intended' }
    $boutIds=@{}
    foreach($preset in $config.boutPresets.PSObject.Properties) {
        $bout=Call Post "$p/bout-rules/$spar" @{name=$preset.Name;parameters=$preset.Value}
        $boutIds[$preset.Name]=$bout.id
    }
    foreach($code in @('TUL','SPARRING')) {
        $id=if($code -eq 'TUL'){$tul}else{$spar}
        $rules=@(foreach($row in $config.disciplines.$code) {
            $r=@{}
            foreach($prop in $row.PSObject.Properties) { if($prop.Name -ne 'boutPreset') { $r[$prop.Name]=$prop.Value } }
            if($row.boutPreset){ $r.boutRulesId=$boutIds[$row.boutPreset] }
            $r
        })
        $saved=@(Call Put "$p/category-rules/$id" @{rules=$rules})
        if($saved.Count -ne $rules.Count){throw "Unexpected rule count for $code"}
        Write-Host "$code : $($saved.Count) active rules"
    }
    Write-Host 'PASS. FBI 352 rules loaded. Verify unspecified bout parameters before competition.'
} finally { $null=Call Post 'auth/logout' @{} }

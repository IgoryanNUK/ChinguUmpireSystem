param([string]$BaseUrl = 'http://127.0.0.1:8080/api/v1')
$ErrorActionPreference = 'Stop'
$secret = Read-Host 'Secretary password' -AsSecureString
$credential = [System.Management.Automation.PSCredential]::new('secretary', $secret)
$password = $credential.GetNetworkCredential().Password
try {
    $login = Invoke-RestMethod -Method Post -Uri "$BaseUrl/auth/login" -ContentType 'application/json; charset=utf-8' -Body (@{password=$password} | ConvertTo-Json -Compress)
} finally { Remove-Variable password, credential, secret -ErrorAction SilentlyContinue }
$headers = @{ Authorization = "Bearer $($login.token)" }
function Post($path, $body) {
    Invoke-RestMethod -Method Post -Uri "$BaseUrl/$path" -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ($body | ConvertTo-Json -Compress)
}
$old = (Invoke-RestMethod -Uri "$BaseUrl/tournaments/active" -Headers $headers).tournament
try {
    $suffix = [guid]::NewGuid().ToString().Substring(0,8)
    $a = Post 'tournaments' @{name="SMOKE A $suffix";startDate='2026-12-20';activate=$true}
    if ($a.databaseState -ne 'READY') { throw 'A not ready' }
    $disc = Invoke-RestMethod -Uri "$BaseUrl/disciplines" -Headers $headers
    if ($disc.Count -ne 2 -or 'TUL' -notin $disc.code -or 'SPARRING' -notin $disc.code) { throw 'Incorrect initial disciplines' }
    $b = Post 'tournaments' @{name="SMOKE B $suffix";startDate='2026-12-21';copyFromId=$a.id;activate=$true}
    if ($a.databaseName -eq $b.databaseName) { throw 'Databases must be independent' }
    $active = (Invoke-RestMethod -Uri "$BaseUrl/tournaments/active" -Headers $headers).tournament
    if ($active.id -ne $b.id) { throw 'Incorrect active tournament' }
    $null = Post "tournaments/$($a.id)/open" @{}
    if ((Invoke-RestMethod -Uri "$BaseUrl/tournaments/active" -Headers $headers).tournament.id -ne $a.id) { throw 'Switch failed' }
    Write-Host "PASS. Test databases retained: $($a.databaseName), $($b.databaseName)"
} finally {
    if ($null -ne $old) { $null = Post "tournaments/$($old.id)/open" @{} }
    else { $null = Post 'tournaments/close' @{} }
    $null = Post 'auth/logout' @{}
}

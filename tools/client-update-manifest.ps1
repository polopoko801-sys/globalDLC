# Tworzy client-update.json (w katalogu repo) dla zbudowanego klienta - launcher czyta go, zeby wykryc nowa wersje.
#
#   powershell -File tools\client-update-manifest.ps1 -Url "https://.../GombalBeta-1.1.jar" [-Notes "co nowego"]
#
# -Url to adres, pod ktorym wystawisz TEN SAM jar (np. zalacznik GitHub Release). Launcher pobiera go,
# sprawdza SHA-256 i rozmiar z manifestu i dopiero wtedy podmienia klienta. Manifest trzeba potem
# opublikowac pod adresem z ustawien launchera (domyslnie: client-update.json w galezi main repo).
param(
    [Parameter(Mandatory = $true)][string]$Url,
    [string]$Notes = "",
    [string]$Jar = ""
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
if (-not $Url.StartsWith('https://')) { throw "Url musi zaczynac sie od https:// (launcher odrzuca inne)." }
if (-not $Jar) {
    $Jar = Get-ChildItem "$root\build\libs\GombalBeta-*.jar" | Where-Object { $_.Name -notmatch '-sources' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $Jar -or -not (Test-Path $Jar)) { throw "Nie znaleziono jara klienta - najpierw gradlew build." }
$version = (Select-String -Path "$root\gradle.properties" -Pattern '^mod_version=(.+)$').Matches[0].Groups[1].Value.Trim()
$sha = (Get-FileHash -Algorithm SHA256 $Jar).Hash.ToLower()
$size = (Get-Item $Jar).Length
$manifest = [ordered]@{ version = $version; url = $Url; sha256 = $sha; size = $size; notes = $Notes }
$out = Join-Path $root 'client-update.json'
[IO.File]::WriteAllText($out, ($manifest | ConvertTo-Json), (New-Object Text.UTF8Encoding $false))
Write-Host "Zapisano $out"
Write-Host "  wersja $version, $([math]::Round($size / 1MB)) MB, sha256 $sha"
Write-Host "Teraz wystaw $Jar pod $Url i opublikuj client-update.json."

param(
    [switch]$Install,
    [string]$Instance = $env:MINECRAFT_INSTANCE,
    [string]$Libraries = $env:MINECRAFT_LIBRARIES,
    [string]$Profile = $env:MINECRAFT_PROFILE,
    [string]$DependencyDir = (Join-Path $PSScriptRoot 'libs')
)
$ErrorActionPreference = 'Stop'
function Find-BridgeJar($dir,$filter) {
    $files = @(Get-ChildItem -LiteralPath $dir -Filter $filter -File)
    if ($files.Count -ne 1) { throw "Expected one $filter in the dependency directory" }
    $files[0].FullName
}
if ($Instance) {
    $Instance = (Resolve-Path -LiteralPath $Instance).Path
    $mods = Join-Path $Instance mods
} elseif ($Install) { throw 'Supply -Instance to install.' }
if ($Libraries -or $Profile) {
    if (!$Libraries -or !$Profile -or !$Instance) { throw 'Supply -Instance, -Libraries and -Profile together.' }
    $lib = (Resolve-Path -LiteralPath $Libraries).Path
    $manifest = Get-Content -Raw -LiteralPath $Profile | ConvertFrom-Json
    $deps = foreach ($item in $manifest.libraries) {
        $p = $item.name.Split(':')
        $classifier = if ($p.Length -gt 3) { "-$($p[3])" } else { '' }
        $path = "$lib/$($p[0].Replace('.','/'))/$($p[1])/$($p[2])/$($p[1])-$($p[2])$classifier.jar"
        if (Test-Path -LiteralPath $path) { $path }
    }
    $nf = "$lib/net/neoforged/neoforge/21.1.267"
    $deps = @((Find-BridgeJar $nf '*-client.jar'),(Find-BridgeJar $nf '*-universal.jar'),
        (Find-BridgeJar "$lib/net/minecraft/client/1.21.1-20240808.144430" '*-srg.jar')) + $deps
    $modSource = $mods
} else {
    $modSource = (Resolve-Path -LiteralPath $DependencyDir).Path
    $deps = (Get-ChildItem -LiteralPath $modSource -Filter '*.jar' -File | Where-Object {
        $_.Name -notmatch 'LittleTiles_BETA|numen-neoforge|CreativeCore'
    }).FullName
}
$numen = Find-BridgeJar $modSource '*numen-neoforge-1.21.1-*.jar'
if ([IO.Path]::GetFileName($numen) -notmatch 'numen-neoforge-1\.21\.1-(\d+\.\d+\.\d+)' -or
    [version]$Matches[1] -lt [version]'0.1.5') {
    throw 'Numen 0.1.5 or later is required.'
}
$lt = Find-BridgeJar $modSource '*LittleTiles_BETA_v1.6.0-pre245_mc1.21.1.jar'
$core = Find-BridgeJar $modSource 'CreativeCore*1.21.1.jar'
Push-Location $PSScriptRoot
try {
    $out = "build/run-$([guid]::NewGuid().ToString('N'))"
    New-Item -Type Directory -Path $out | Out-Null
    # The Windows Java launcher reads argument files using the system code page.
    # Keep localized mod filenames out of Java argument files.
    Copy-Item -LiteralPath $numen -Destination "$out/Numen.jar"
    $numen = (Resolve-Path -LiteralPath "$out/Numen.jar").Path
    Copy-Item -LiteralPath $lt -Destination "$out/LittleTiles.jar"
    $lt = "$out/LittleTiles.jar"
    Push-Location $out
    try {
        jar xf $numen META-INF/jarjar
        if ($LASTEXITCODE) { throw 'Missing Numen plugin' }
        $plugin = Find-BridgeJar META-INF/jarjar '*minecraft*.jar'
    } finally { Pop-Location }
    $sep = [IO.Path]::PathSeparator
    $cp = (@($numen,$plugin,$lt,$core) + $deps | Select-Object -Unique) -join $sep
    # Use javac argument files to avoid Windows command-line length limits.
    $cp = $cp.Replace('\','/')
    $utf = [Text.UTF8Encoding]::new($false)
    [IO.File]::WriteAllText("$PSScriptRoot/$out/path.args", ('-cp "' + $cp + '"'), $utf)
    $platform = "versions/neoforge-1.21.1"
    $main = (Get-ChildItem src/main/java,"$platform/java" -Recurse -Filter *.java).FullName
    javac "-J-Duser.language=en" -Xlint:deprecation -encoding UTF-8 -proc:none -parameters --release 21 "@$out/path.args" -d "$out/classes" $main
    if ($LASTEXITCODE) { throw 'Compile failed' }
    [IO.File]::WriteAllText("$PSScriptRoot/$out/test.args", ('-cp "' + $out + '/classes' + $sep + $out + '/tests' + $sep + $cp + '"'), $utf)
    $tests = (Get-ChildItem src/test,"$platform/test" -Recurse -Filter *.java).FullName
    javac -encoding UTF-8 -proc:none --release 21 "@$out/test.args" -d "$out/tests" $tests
    if ($LASTEXITCODE) { throw 'Test compile failed' }
    java -ea "@$out/test.args" bridge.BridgeTest
    if ($LASTEXITCODE) { throw 'Tests failed' }
    $artifact = "numen-littletiles-0.9.8-beta.jar"
    jar --create --file "build/$artifact" -C "$out/classes" . -C src/main/resources . -C "$platform/resources" . LICENSE THIRD_PARTY_NOTICES.md LICENSES
    if ($LASTEXITCODE) { throw 'Packaging failed' }
    $entries = jar tf "build/$artifact"
    if ($LASTEXITCODE -or ($entries -match '^team/creative/|Test\.class$')) {
        throw 'Unexpected test or dependency classes in the mod artifact'
    }
    $skill = 'numen/skills/littletiles/littletiles-building'
    foreach ($page in Get-ChildItem -LiteralPath "src/main/resources/$skill" -File -Filter '*.md') {
        if ($entries -cnotcontains "$skill/$($page.Name)") { throw "Missing skill page $($page.Name)" }
    }
    if ($Install) {
        $config = Join-Path $Instance 'config/numen-littletiles.properties'
        if (!(Test-Path -LiteralPath $config)) {
            Copy-Item -LiteralPath 'numen-littletiles.properties' -Destination $config
        } else {
            # Keep user values and comments. Add the documentation for newly introduced settings.
            $existing = [IO.File]::ReadAllText($config)
            $sections = [IO.File]::ReadAllText((Resolve-Path 'numen-littletiles.properties').Path) -split '\r?\n\r?\n'
            $additions = foreach ($section in $sections) {
                if ($section -match '(?m)^([A-Za-z]+)=') {
                    $key = $Matches[1]
                    if ($existing -notmatch "(?m)^\s*$key(?:\s|=|:)") { $section.TrimEnd() }
                }
            }
            if ($additions) {
                Copy-Item -LiteralPath $config -Destination (Join-Path $out 'previous.properties')
                [IO.File]::AppendAllText($config, "`n`n" + ($additions -join "`n`n") + "`n", $utf)
            }
        }
        $older = @(Get-ChildItem -LiteralPath $mods -File | Where-Object { $_.Name -match '^numen-littletiles-0\.(?:[1-8]\.0|9\.[34567]-beta)\.jar$' })
        if ($older.Count -gt 1) { throw 'Multiple older versions installed' }
        $target = Join-Path $mods $artifact
        if ($older.Count -eq 1) {
            $previous = $older[0].FullName
            if (Test-Path -LiteralPath $target) { throw "Both bridge versions are present in $mods" }
            $backup = Join-Path $out $older[0].Name
            Move-Item -LiteralPath $previous -Destination $backup
            try { Copy-Item -LiteralPath "build/$artifact" -Destination $target }
            catch { Move-Item -LiteralPath $backup -Destination $previous; throw }
        } else { Copy-Item -LiteralPath "build/$artifact" -Destination $target }
    }
    Write-Output "$artifact SHA256 $((Get-FileHash "build/$artifact").Hash)"
} finally { Pop-Location }

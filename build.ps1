param(
    [string]$Target = 'neoforge-1.21.1',
    [switch]$Install,
    [string]$Instance = $env:MINECRAFT_INSTANCE,
    [string]$Libraries = $env:MINECRAFT_LIBRARIES,
    [string]$Profile = $env:MINECRAFT_PROFILE,
    [string]$DependencyDir = (Join-Path $PSScriptRoot 'libs')
)
$ErrorActionPreference = 'Stop'
$targets = @(Get-ChildItem -LiteralPath "$PSScriptRoot/versions" -Directory |
    Where-Object { Test-Path -LiteralPath "$($_.FullName)/target.psd1" } | ForEach-Object Name)
if ($Target -ceq 'list') { $targets; return }
if ($targets -cnotcontains $Target) { throw "Choose a target from $($targets -join ', ')" }
$platform = "$PSScriptRoot/versions/$Target"
$spec = Import-PowerShellDataFile -LiteralPath "$platform/target.psd1"
$mc = $spec.Minecraft
$java = $spec.Java
$release = (Get-Content -Raw -LiteralPath "$PSScriptRoot/version.txt").Trim()
$artifact = "numen-littletiles-$Target-$release.jar"
if ("$($spec.Loader)-$mc" -cne $Target) { throw 'Target and directory disagree' }
$forge = $spec.Namespace -eq 'srg'
if ($forge) { . "$PSScriptRoot/tools/forge.ps1" }
function Find-BridgeJar($dir,$filter) {
    $files = @(Get-ChildItem -LiteralPath $dir -Filter $filter -File)
    if ($files.Count -ne 1) { throw "Expected one $filter in the dependency directory" }
    $files[0].FullName
}
if ($Instance) {
    $Instance = (Resolve-Path -LiteralPath $Instance).Path
    $mods = Join-Path $Instance mods
} elseif ($Install) { throw 'Supply -Instance to install.' }
if ($Install) {
    $older = @(Get-ChildItem -LiteralPath $mods -File -Filter 'numen-littletiles-*.jar' |
        Where-Object { $_.Name -ne $artifact })
    if ($older.Count -gt 1) { throw 'Multiple other bridge versions installed' }
    $destination = Join-Path $mods $artifact
    if ($older.Count -eq 1) {
        $suffix = [regex]::Escape("$Target-")
        if ($older[0].Name -notmatch "^numen-littletiles-$suffix\d" -and
            ($forge -or $older[0].Name -notmatch '^numen-littletiles-0\.\d+\.\d+(-beta)?\.jar$')) {
            throw 'Different target or unrecognized bridge already installed. Check the instance.'
        }
        if (Test-Path -LiteralPath $destination) { throw 'Two bridge versions are present.' }
    }
}
if ($forge -and !$Libraries) { throw 'Forge requires -Libraries and -Profile for runtime mappings.' }
if ($Libraries -or $Profile) {
    if (!$Libraries -or !$Profile -or !$Instance) { throw 'Supply -Instance, -Libraries and -Profile together.' }
    $lib = (Resolve-Path -LiteralPath $Libraries).Path
    $manifest = Get-Content -Raw -LiteralPath $Profile | ConvertFrom-Json
    if ($forge) {
        $chain = Resolve-ForgeToolchain $lib $spec
        if (!($manifest.libraries.name -like "net.minecraftforge:fmlloader:$mc-*")) {
            throw "Expected a merged Forge $mc client profile"
        }
    } elseif (!($manifest.libraries.name -like "net.neoforged:*")) {
        throw "Expected a merged NeoForge client profile"
    }
    $deps = foreach ($item in $manifest.libraries) {
        if ($forge -and $item.name -match '^net\.minecraftforge:(?:fml\w+|forge|javafmllanguage|lowcodelanguage|mclanguage):') { continue }
        $p = $item.name.Split(':')
        $classifier = if ($p.Length -gt 3) { "-$($p[3])" } else { '' }
        $path = "$lib/$($p[0].Replace('.','/'))/$($p[1])/$($p[2])/$($p[1])-$($p[2])$classifier.jar"
        if (Test-Path -LiteralPath $path) { $path }
    }
    if (!$forge) {
        $nf = "$lib/net/neoforged/neoforge/$($spec.LoaderVersion)"
        $deps = @((Find-BridgeJar $nf '*-client.jar'),(Find-BridgeJar $nf '*-universal.jar'),
            (Find-BridgeJar "$lib/net/minecraft/client/$($spec.Mappings)" '*-srg.jar')) + $deps
    }
    $modSource = $mods
} else {
    $modSource = (Resolve-Path -LiteralPath $DependencyDir).Path
    $deps = (Get-ChildItem -LiteralPath $modSource -Filter '*.jar' -File | Where-Object {
        $_.Name -notmatch 'LittleTiles_BETA|numen-neoforge|CreativeCore'
    }).FullName
}
$numen = Find-BridgeJar $modSource "*numen-$Target-*.jar"
if ([IO.Path]::GetFileName($numen) -notmatch ("numen-" + [regex]::Escape($Target) + '-(\d+\.\d+\.\d+)') -or
    [version]$Matches[1] -lt [version]'0.1.5') {
    throw 'Numen 0.1.5 or later is required.'
}
$lt = Find-BridgeJar $modSource "*LittleTiles_BETA_v$($spec.Tiles)_mc$mc.jar"
$core = Find-BridgeJar $modSource "*CreativeCore*$mc.jar"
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
    Copy-Item -LiteralPath $core -Destination "$out/CreativeCore.jar"
    $core = "$out/CreativeCore.jar"
    Push-Location $out
    try {
        jar xf $numen META-INF/jarjar
        if ($LASTEXITCODE) { throw 'Missing Numen plugin' }
        $plugin = Find-BridgeJar META-INF/jarjar '*minecraft*.jar'
    } finally { Pop-Location }
    $sep = [IO.Path]::PathSeparator
    $modsForCompile = @($numen,$plugin,$lt,$core)
    if ($forge) {
        $mapped = "$out/mapped.jar"
        Invoke-ForgeMapping $chain compile $out ($chain.Game + $modsForCompile) "$out/combined.jar" $mapped
        # Keep Numen resources behind mapped classes for its MCP transport tests.
        $modsForCompile = @($mapped,$numen)
    }
    $cp = (($modsForCompile + $deps) | Select-Object -Unique) -join $sep
    # Use javac argument files to avoid Windows command-line length limits.
    $cp = $cp.Replace('\','/')
    $utf = [Text.UTF8Encoding]::new($false)
    [IO.File]::WriteAllText("$PSScriptRoot/$out/path.args", ('-cp "' + $cp + '"'), $utf)
    $main = (Get-ChildItem src/main/java,"$platform/java" -Recurse -Filter *.java).FullName
    javac "-J-Duser.language=en" -Xlint:deprecation -encoding UTF-8 -proc:none -parameters --release $java "@$out/path.args" -d "$out/classes" $main
    if ($LASTEXITCODE) { throw 'Compile failed' }
    [IO.File]::WriteAllText("$PSScriptRoot/$out/test.args", ('-cp "' + $out + '/classes' + $sep + $out + '/tests' + $sep + $cp + '"'), $utf)
    $tests = (Get-ChildItem src/test,"$platform/test" -Recurse -Filter *.java).FullName
    javac -encoding UTF-8 -proc:none --release $java "@$out/test.args" -d "$out/tests" $tests
    if ($LASTEXITCODE) { throw 'Test compile failed' }
    java "-Dfile.encoding=UTF-8" -ea "@$out/test.args" bridge.BridgeTest
    if ($LASTEXITCODE) { throw 'Tests failed' }
    $resources = "$out/resources"
    Copy-Item -Recurse -LiteralPath "$platform/resources" -Destination $resources
    $descriptor = "$PSScriptRoot/$resources/$($spec.Descriptor)"
    $metadata = [IO.File]::ReadAllText($descriptor).Replace('@VERSION@',$release)
    if (!$metadata.Contains("[$mc]") -or !$metadata.Contains("[$($spec.Tiles)]")) {
        throw 'Descriptor and build dependencies disagree'
    }
    [IO.File]::WriteAllText($descriptor,$metadata,$utf)
    jar --create --file "$out/bridge.jar" -C "$out/classes" . -C src/main/resources . -C "$resources" . LICENSE THIRD_PARTY_NOTICES.md LICENSES
    if ($LASTEXITCODE) { throw 'Packaging failed' }
    if ($forge) {
        Invoke-ForgeMapping $chain runtime $out @($mapped) "$out/bridge.jar" "$out/runtime.jar"
        $runtime = "$out/runtime.jar"
    } else { $runtime = "$out/bridge.jar" }
    $entries = jar tf $runtime
    if ($LASTEXITCODE -or ($entries -match '^(?:team/creative|com/dwinovo|net/minecraft)/|Test\.class$') -or
        $entries -cnotcontains $spec.Descriptor -or @($entries -match '^META-INF/(?:neoforge\.)?mods\.toml$').Count -ne 1) {
        throw 'Unexpected test or dependency classes in the mod artifact'
    }
    $skill = 'numen/skills/littletiles/littletiles-building'
    foreach ($page in Get-ChildItem -LiteralPath "src/main/resources/$skill" -File -Filter '*.md') {
        if ($entries -cnotcontains "$skill/$($page.Name)") { throw "Missing skill page $($page.Name)" }
    }
    if ($forge) {
        $bytecode = javap -p -c -cp $runtime bridge.CameraAccess
        if ($LASTEXITCODE -or !($bytecode -match 'net/minecraft/core/BlockPos\.m_\d+_')) {
            throw 'Expected SRG names in the Forge artifact'
        }
    }
    Copy-Item -LiteralPath $runtime -Destination "build/$artifact"
    if ($Install) {
        New-Item -ItemType Directory -Force (Join-Path $Instance config) | Out-Null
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
        if ($older.Count -eq 1) {
            $previous = $older[0].FullName
            $backup = Join-Path $out $older[0].Name
            Move-Item -LiteralPath $previous -Destination $backup
            try { Copy-Item -LiteralPath "build/$artifact" -Destination $destination }
            catch { Move-Item -LiteralPath $backup -Destination $previous; throw }
        } else { Copy-Item -LiteralPath "build/$artifact" -Destination $destination }
    }
    Write-Output "$artifact SHA256 $((Get-FileHash "build/$artifact").Hash)"
} finally { Pop-Location }

param([switch]$Install, [string]$Instance = (Split-Path $PSScriptRoot))
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $mods = Join-Path $Instance mods
    $lib = Join-Path $Instance '..\..\libraries'
    function Find-BridgeJar($dir,$filter) {
        $files = @(Get-ChildItem -LiteralPath $dir -Filter $filter -File)
        if ($files.Count -ne 1) { throw "Expected one $filter in $dir" }
        $files[0].FullName
    }
    $numen = Find-BridgeJar $mods 'numen-neoforge-1.21.1-0.1.5.jar'
    $lt = Find-BridgeJar $mods '*LittleTiles_BETA_v1.6.0-pre245_mc1.21.1.jar'
    $core = Find-BridgeJar $mods 'CreativeCore*1.21.1.jar'
    $nf = "$lib\net\neoforged\neoforge\21.1.267"
    $profile = Get-Content -Raw (Join-Path $Instance "$(Split-Path $Instance -Leaf).json") | ConvertFrom-Json
    $deps = foreach ($item in $profile.libraries) {
        $p = $item.name.Split(':')
        $classifier = if ($p.Length -gt 3) { "-$($p[3])" } else { '' }
        $path = "$lib\$($p[0].Replace('.','/'))\$($p[1])\$($p[2])\$($p[1])-$($p[2])$classifier.jar"
        if (Test-Path -LiteralPath $path) { $path }
    }
    $out = "build/run-$([guid]::NewGuid().ToString('N'))"
    New-Item -Type Directory -Path $out | Out-Null
    # The Windows Java launcher reads argument files using the system code page.
    # Use an ASCII path for the localized LittleTiles filename.
    Copy-Item -LiteralPath $lt -Destination "$out/LittleTiles.jar"
    $lt = "$out/LittleTiles.jar"
    Push-Location $out
    try {
        jar xf $numen META-INF/jarjar
        if ($LASTEXITCODE) { throw 'Missing Numen plugin' }
        $plugin = Find-BridgeJar META-INF/jarjar '*minecraft*.jar'
    } finally { Pop-Location }
    $cp = (@($numen,$plugin,$lt,$core,(Find-BridgeJar $nf '*-client.jar'),
        (Find-BridgeJar $nf '*-universal.jar'),
        (Find-BridgeJar "$lib\net\minecraft\client\1.21.1-20240808.144430" '*-srg.jar')) + $deps | Select-Object -Unique) -join ';'
    # Use javac argument files to avoid Windows command-line length limits.
    $cp = $cp.Replace('\','/')
    $utf = [Text.UTF8Encoding]::new($false)
    [IO.File]::WriteAllText("$PSScriptRoot/$out/path.args", ('-cp "' + $cp + '"'), $utf)
    $main = (Get-ChildItem src/main/java -Recurse -Filter *.java).FullName
    javac "-J-Duser.language=en" -Xlint:deprecation -encoding UTF-8 -proc:none -parameters --release 21 "@$out/path.args" -d "$out/classes" $main
    if ($LASTEXITCODE) { throw 'Compile failed' }
    [IO.File]::WriteAllText("$PSScriptRoot/$out/test.args", ('-cp "' + $out + '/classes;' + $out + '/tests;' + $cp + '"'), $utf)
    javac -encoding UTF-8 -proc:none --release 21 "@$out/test.args" -d "$out/tests" src/test/BridgeTest.java
    if ($LASTEXITCODE) { throw 'Test compile failed' }
    java -ea "@$out/test.args" bridge.BridgeTest
    if ($LASTEXITCODE) { throw 'Tests failed' }
    $artifact = "numen-littletiles-0.1.0.jar"
    jar --create --file "build/$artifact" -C "$out/classes" . -C src/main/resources .
    if ($LASTEXITCODE) { throw 'Packaging failed' }
    if ($Install) { Copy-Item -LiteralPath "build/$artifact" -Destination $mods }
    Get-FileHash "build/$artifact"
} finally { Pop-Location }

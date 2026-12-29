param([string]$Config = (Join-Path $PSScriptRoot 'targets.local.json'))
$ErrorActionPreference = 'Stop'
$matrix = Get-Content -Raw -LiteralPath $Config | ConvertFrom-Json -AsHashtable
$targets = @(& "$PSScriptRoot/build.ps1" -Target list)
if (!$targets.Count) { throw 'No build targets found.' }
foreach ($target in $targets) {
    if (!$matrix.Contains($target)) { throw "Missing build configuration for $target" }
    foreach ($name in $matrix[$target].Keys) {
        if ($name -notin 'Instance','Libraries','Profile','DependencyDir','JavaHome') {
            throw "Unsupported build option $name for $target"
        }
    }
}

# The two suites deliberately exercise the same examples. Run them sequentially.
$originalPath = $env:PATH
try {
    foreach ($target in $targets) {
        $params = $matrix[$target].Clone()
        $env:PATH = $originalPath
        if ($params.JavaHome) {
            $bin = Join-Path $params.JavaHome bin
            foreach ($tool in 'java','javac','jar') {
                if (!(Test-Path "$bin/$tool") -and !(Test-Path "$bin/$tool.exe")) {
                    throw "Missing $tool under JavaHome for $target"
                }
            }
            $env:PATH = $bin + [IO.Path]::PathSeparator + $originalPath
        }
        $params.Remove('JavaHome')
        Write-Output "Building $target"
        & "$PSScriptRoot/build.ps1" -Target $target @params
    }
} finally { $env:PATH = $originalPath }

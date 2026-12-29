# Uses the official mappings and Forge tools locally. Only the reobfuscated bridge ships.
function Resolve-ForgeToolchain($Root,$Spec) {
    $mc = $Spec.Mappings
    $version = "$($Spec.Minecraft)-$($Spec.LoaderVersion)"
    $forge = "$Root/net/minecraftforge"
    $loader = "$forge/forge/$version"
    $game = @(
        (Find-BridgeJar $loader '*-client.jar')
        (Find-BridgeJar $loader '*-universal.jar')
        (Find-BridgeJar "$Root/net/minecraft/client/$mc" '*-srg.jar')
    )
    foreach ($module in 'fmlcore','fmlloader','fmlearlydisplay','javafmllanguage','lowcodelanguage','mclanguage') {
        $game += Find-BridgeJar "$forge/$module/$version" "$module-$version.jar"
    }
    $tools = @(
        (Find-BridgeJar "$forge/ForgeAutoRenamingTool/1.0.6" 'ForgeAutoRenamingTool-1.0.6.jar')
        (Find-BridgeJar "$forge/srgutils/0.5.10" 'srgutils-0.5.10.jar')
    )
    foreach ($asm in 'asm','asm-commons','asm-tree','asm-util','asm-analysis') {
        $tools += Find-BridgeJar "$Root/org/ow2/asm/$asm/9.7.1" "$asm-9.7.1.jar"
    }
    @{
        Game = $game
        Tools = $tools
        RuntimeNames = Find-BridgeJar "$Root/de/oceanlabs/mcp/mcp_config/$mc" '*-mappings-merged.txt'
        OfficialNames = Find-BridgeJar "$Root/net/minecraft/client/$mc" '*-mappings.txt'
    }
}

function Invoke-ForgeMapping($Chain,$Mode,$RunDir,$Classpath,$SourceJar,$ResultJar) {
    $list = "$RunDir/$Mode.txt"
    $log = "$RunDir/$Mode.log"
    $Classpath | Set-Content -LiteralPath $list -Encoding utf8NoBOM
    java -cp ($Chain.Tools -join [IO.Path]::PathSeparator) tools/ForgeMappings.java $Mode `
        $Chain.RuntimeNames $Chain.OfficialNames $list $SourceJar $ResultJar *> $log
    if ($LASTEXITCODE -or !(Test-Path -LiteralPath $ResultJar)) {
        Get-Content -LiteralPath $log -Tail 15
        throw "Forge mapping failed. See $log"
    }
}

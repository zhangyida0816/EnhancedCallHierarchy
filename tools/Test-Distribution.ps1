# Run from the project root after buildPlugin, with JDK 21 on PATH.
param(
    [string]$IdeaHome = ".sdk/idea",
    [string]$JbrHome = ".sdk/jbr",
    [string]$GradleHome = ".sdk/gradle/gradle-8.10.2",
    [string]$Zip = "build/distributions/EnhancedCallHierarchy-1.0.3.zip",
    [ValidateRange(0,100000)][int]$StressRounds = 0,
    [ValidateRange(768,4096)][int]$HeapMiB = 2048
)
$ErrorActionPreference = "Stop"
$IdeaHome = (Resolve-Path -LiteralPath $IdeaHome).Path
$GradleHome = (Resolve-Path -LiteralPath $GradleHome).Path
$java = (Resolve-Path -LiteralPath "$JbrHome/bin/java.exe").Path
$root = (New-Item -ItemType Directory -Path ("build/zip-test-" + [guid]::NewGuid().ToString("N"))).FullName
$info = Get-Content -LiteralPath "$IdeaHome/product-info.json" -Raw | ConvertFrom-Json
if ($info.buildNumber -ne '242.21829.142') { throw 'Expected SDK build 242.21829.142' }
$launch = $info.launch | Where-Object { $_.os -eq 'Windows' -and $_.arch -eq 'amd64' } | Select-Object -First 1
$vm = ($launch.additionalJvmArguments -replace '%IDE_HOME%', $IdeaHome) | Where-Object { $_ -notmatch 'paths.selector|splash' }
$cp = "$IdeaHome/lib/*;$IdeaHome/lib/modules/*;$IdeaHome/plugins/java/lib/modules/*;$IdeaHome/plugins/java/lib/*;$GradleHome/lib/junit-4.13.2.jar;$GradleHome/lib/hamcrest-core-1.3.jar;$GradleHome/lib/plugins/opentest4j-1.3.0.jar;$root/classes"
$Zip = (Resolve-Path -LiteralPath $Zip).Path
& javac -proc:none -encoding UTF-8 -cp $cp -d "$root/classes" tools/DistributionCheck.java src/test/java/local/callhierarchy/integration/BaselineTest.java
if ($LASTEXITCODE) { throw "Archive test compilation failed" }
function Invoke-HierarchyCheck([string]$Name, [string]$Classpath, [string[]]$Tests, [string]$NativeOnly) {
    $dir = "$root/$Name"
    & $java @vm "-Didea.home.path=$IdeaHome" "-Didea.system.path=$dir/system" "-Didea.config.path=$dir/config" `
        "-Didea.plugins.path=$dir/plugins" "-Didea.log.path=$dir/log" "-Didea.force.use.core.classloader=true" `
        "-Didea.use.core.classloader.for.plugin.path=true" "-Djava.awt.headless=true" "-Didea.is.unit.test=true" `
        "-Dhierarchy.archive=$Zip" "-Dhierarchy.unpack=$root/unpacked" `
        "-DexpectNativeOnly=$NativeOnly" "-Dhierarchy.stress.rounds=$StressRounds" -ea "-Xmx${HeapMiB}m" -cp $Classpath org.junit.runner.JUnitCore @Tests
    if ($LASTEXITCODE) { throw "$Name failed" }
}
$baseline = 'local.callhierarchy.integration.BaselineTest'
Invoke-HierarchyCheck 'native' $cp @($baseline,'DistributionCheck') 'true'
$jar = Get-ChildItem "$root/unpacked/EnhancedCallHierarchy/lib" -Filter '*.jar'
if ($jar.Count -ne 1) { throw "Expected one plugin JAR" }
$files = (Get-ChildItem src/test/java -Recurse -Filter *.java).FullName
& javac -proc:none -encoding UTF-8 -cp "$cp;$($jar.FullName)" -d "$root/classes" $files
if ($LASTEXITCODE) { throw "Test compilation failed" }
$testRoot = (Resolve-Path 'src/test/java').Path
$suites = @(Get-ChildItem $testRoot -Recurse -Filter '*Test.java' | Sort-Object FullName | ForEach-Object {
    $_.FullName.Substring($testRoot.Length + 1).Replace('\','.').Replace('/','.').Replace('.java','')
})
if ($suites -notcontains $baseline -or $suites -notcontains 'local.callhierarchy.integration.StabilityTest') {
    throw 'Required integration tests missing'
}
Invoke-HierarchyCheck 'packaged' "$cp;$($jar.FullName)" $suites 'false'
Get-FileHash -LiteralPath $Zip -Algorithm SHA256

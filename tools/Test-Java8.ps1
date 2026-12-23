param([Parameter(Mandatory=$true)][string]$Java8Home)
$ErrorActionPreference = 'Stop'
$bin = (Resolve-Path -LiteralPath "$Java8Home/bin").Path
$out = (New-Item -ItemType Directory -Path ("build/java8-" + [guid]::NewGuid().ToString("N"))).FullName
& "$bin/javac.exe" -version
if ($LASTEXITCODE) { throw "JDK not found" }
$fixtures = (Get-ChildItem src/test/testData/java8 -File -Recurse -Filter *.java).FullName
& "$bin/javac.exe" -encoding UTF-8 -d $out $fixtures `
    review-1.0.1/DispatchOracle.java review-1.0.3/RuntimeCheck.java
if ($LASTEXITCODE) { throw "Java 8 controls did not compile" }
foreach ($main in @("DispatchOracle","RuntimeCheck")) {
    & "$bin/java.exe" -ea -cp $out $main
    if ($LASTEXITCODE) { throw "$main failed" }
}
python -X utf8 review-1.0.2/Check-Java8.py $Java8Home
if ($LASTEXITCODE) { throw "Review snippets did not compile" }

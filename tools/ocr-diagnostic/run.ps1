param(
    [Parameter(Mandatory = $true, Position = 0)] [string] $Image,
    [Parameter(Mandatory = $true, Position = 1)] [int] $X1,
    [Parameter(Mandatory = $true, Position = 2)] [int] $Y1,
    [Parameter(Mandatory = $true, Position = 3)] [int] $X2,
    [Parameter(Mandatory = $true, Position = 4)] [int] $Y2
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $root
try {
    & .\mvnw.cmd -q -pl modules/vision -am compile -DskipTests
    if ($LASTEXITCODE -ne 0) { throw 'Maven compilation failed' }
    New-Item -ItemType Directory -Force tools/ocr-diagnostic/target/classes | Out-Null
    & .\mvnw.cmd -q -f tools/ocr-diagnostic/pom.xml dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
    if ($LASTEXITCODE -ne 0) { throw 'Maven classpath resolution failed' }
    $dependencies = (Get-Content -Raw tools/ocr-diagnostic/target/classpath.txt).Trim()
    $classpath = "modules/api/target/classes;modules/vision/target/classes;$dependencies"
    & javac --release 21 -cp $classpath -d tools/ocr-diagnostic/target/classes tools/ocr-diagnostic/src/OcrDiagnostic.java
    if ($LASTEXITCODE -ne 0) { throw 'Diagnostic compilation failed' }
    & java -cp "tools/ocr-diagnostic/target/classes;$classpath" OcrDiagnostic $Image $X1 $Y1 $X2 $Y2
    if ($LASTEXITCODE -ne 0) { throw 'OCR diagnostic failed' }
} finally {
    Pop-Location
}

$ErrorActionPreference = 'Stop'

Push-Location -LiteralPath $PSScriptRoot
$previousEnvironment = @{}
$variableNames = 'GROCERY_DB_URL', 'GROCERY_DB_USER', 'GROCERY_DB_PASSWORD', 'GROCERY_BIND_HOST', 'GROCERY_SECURE_COOKIES', 'PORT'
foreach ($name in $variableNames) {
    $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

try {
    $javac = (Get-Command javac.exe -ErrorAction Stop).Source
    $java = (Get-Command java.exe -ErrorAction Stop).Source
    $sourceFiles = (Get-ChildItem -LiteralPath '.\src' -Recurse -Filter '*.java' -File).FullName

    & $javac -encoding UTF-8 -cp 'src/runtime/lib/*' -d out $sourceFiles
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }

    $env:GROCERY_DB_URL = 'jdbc:mysql://127.0.0.1:3306/grocery_store_demo'
    $env:GROCERY_DB_USER = Read-Host 'Local MySQL username'
    $password = Read-Host 'Local MySQL password' -AsSecureString
    $env:GROCERY_DB_PASSWORD = [Net.NetworkCredential]::new('', $password).Password
    $env:GROCERY_BIND_HOST = '127.0.0.1'
    $env:GROCERY_SECURE_COOKIES = 'false'
    $env:PORT = '8080'
    $classPath = (Join-Path $PSScriptRoot 'out') + ';' + (Join-Path $PSScriptRoot 'src/runtime/lib/*')

    Push-Location -LiteralPath '.\src\runtime'
    try {
        & $java -cp $classPath runtime.CreateLocalDatabase
        if ($LASTEXITCODE -ne 0) { throw 'Could not create the local demo database.' }
        & $java -cp $classPath runtime.InitializeDatabase
        if ($LASTEXITCODE -ne 0) { throw 'Could not initialize the demo database tables.' }
        $originalSeed = Join-Path $PSScriptRoot 'database/seed.sql'
        & $java -cp $classPath runtime.SeedLocalDemo $originalSeed
        if ($LASTEXITCODE -ne 0) { throw 'Could not load the original sample data.' }
        $webRoot = Join-Path $PSScriptRoot 'web'
        & $java "-Dgrocery.web.root=$webRoot" -cp $classPath grocerystore.Main
        if ($LASTEXITCODE -ne 0) { throw 'The application stopped with an error.' }
    } finally {
        Pop-Location
    }
} finally {
    foreach ($name in $variableNames) {
        [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
    }
    Pop-Location
}

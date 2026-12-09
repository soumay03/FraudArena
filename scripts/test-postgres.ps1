# Starts two disposable databases, including one for the legacy-schema upgrade test.
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$container = 'arena-it-' + [Guid]::NewGuid().ToString('N')
$password = [Guid]::NewGuid().ToString('N')
$keys = @('ARENA_TEST_DB_URL','ARENA_TEST_LEGACY_DB_URL','ARENA_TEST_DB_USERNAME','ARENA_TEST_DB_PASSWORD','POSTGRES_PASSWORD')
$saved = @{}
foreach ($key in $keys) { $saved[$key] = [Environment]::GetEnvironmentVariable($key) }
$started = $false
Push-Location $project
try {
    $env:POSTGRES_PASSWORD = $password
    docker run --detach --rm --name $container --env POSTGRES_PASSWORD --env POSTGRES_DB=arena_it --publish 127.0.0.1::5432 postgres:17 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not start PostgreSQL with Docker.' }
    $started = $true
    $portLine = docker port $container 5432/tcp
    $port = [int]($portLine.Split(':')[-1])
    $deadline = [DateTime]::UtcNow.AddSeconds(60)
    do {
        docker exec $container pg_isready -q -h 127.0.0.1 -U postgres
        if ($LASTEXITCODE -eq 0) { break }
        if ([DateTime]::UtcNow -ge $deadline) { throw 'PostgreSQL startup timed out.' }
        Start-Sleep -Milliseconds 500
    } while ($true)
    docker exec $container createdb -U postgres arena_upgrade
    if ($LASTEXITCODE -ne 0) { throw 'Could not create the upgrade test database.' }
    $env:ARENA_TEST_DB_URL = "jdbc:postgresql://127.0.0.1:$port/arena_it"
    $env:ARENA_TEST_LEGACY_DB_URL = "jdbc:postgresql://127.0.0.1:$port/arena_upgrade"
    $env:ARENA_TEST_DB_USERNAME = 'postgres'
    $env:ARENA_TEST_DB_PASSWORD = $password
    & .\mvnw.cmd '-Dmaven.repo.local=.maven-cache' --no-transfer-progress verify
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL test suite failed.' }
} finally {
    if ($started) { docker stop $container | Out-Null }
    foreach ($key in $keys) { [Environment]::SetEnvironmentVariable($key, $saved[$key]) }
    Pop-Location
}

param(
    [switch]$Clean,
    [switch]$Offline,
    [string]$WorkRoot = (Join-Path ([IO.Path]::GetTempPath()) 'ScreenQR-builds'),
    [string]$GradleExecutable
)
$ErrorActionPreference = 'Stop'
$workBase = [IO.Path]::GetFullPath($WorkRoot)
if ($workBase -match '[^\x00-\x7F]') { throw 'Укажите -WorkRoot с латинским путём.' }
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) {
    throw 'Нужен JDK 17: укажите JAVA_HOME для этого окна PowerShell.'
}
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
if (-not $sdk -or -not (Test-Path (Join-Path $sdk 'platforms\android-35\android.jar'))) {
    throw 'Укажите ANDROID_HOME: нужен Android SDK Platform 35, Build Tools 35.0.0 и Platform Tools.'
}
if ($sdk -match '[^\x00-\x7F]') { throw 'Android SDK должен находиться в папке с латинским путём.' }
$savedGradleHome = $env:GRADLE_USER_HOME
$savedAndroidHome = $env:ANDROID_HOME
$savedAndroidUser = $env:ANDROID_USER_HOME
$stage = [IO.Path]::GetFullPath((Join-Path $workBase ([guid]::NewGuid().ToString('N'))))
if (-not $stage.StartsWith($workBase + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { throw 'Недопустимый путь сборки.' }
New-Item -ItemType Directory -Path $stage -Force | Out-Null
$success = $false
Push-Location $PSScriptRoot
try {
    $signingDir = Join-Path $PSScriptRoot '.signing'
    $keyStore = Join-Path $signingDir 'debug.keystore'
    if (-not (Test-Path -LiteralPath $keyStore)) {
        New-Item -ItemType Directory -Force -Path $signingDir | Out-Null
        & (Join-Path $env:JAVA_HOME 'bin\keytool.exe') -genkeypair -keystore $keyStore -storepass android -keypass android -alias androiddebugkey -dname 'CN=ScreenQR Development' -keyalg RSA -keysize 2048 -validity 10000
        if ($LASTEXITCODE -ne 0) { throw 'Не удалось создать подпись тестовой сборки.' }
    }
    foreach ($name in @('build.gradle','settings.gradle','gradle.properties','gradlew','gradlew.bat','gradle','.signing')) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination $stage -Recurse
    }
    New-Item -ItemType Directory -Path (Join-Path $stage 'app') | Out-Null
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'app\build.gradle') -Destination (Join-Path $stage 'app')
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'app\src') -Destination (Join-Path $stage 'app') -Recurse
    $lock = Join-Path $PSScriptRoot 'app\gradle.lockfile'
    if (Test-Path -LiteralPath $lock) { Copy-Item -LiteralPath $lock -Destination (Join-Path $stage 'app') }
    if (-not $env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME = Join-Path ([Environment]::GetFolderPath('UserProfile')) '.gradle' }
    if ($env:GRADLE_USER_HOME -match '[^\x00-\x7F]') { $env:GRADLE_USER_HOME = Join-Path $workBase 'gradle-home' }
    $env:ANDROID_HOME = $sdk
    $env:ANDROID_USER_HOME = Join-Path $workBase 'android-user'
    Set-Location -LiteralPath $stage
    $tasks = @('testDebugUnitTest','lintDebug','assembleDebug','--console=plain')
    if ($Clean) { $tasks = @('clean') + $tasks }
    if ($Offline) { $tasks += '--offline' }
    $command = if ($GradleExecutable) { $GradleExecutable } else { Join-Path $stage 'gradlew.bat' }
    & $command @tasks
    if ($LASTEXITCODE -ne 0) { throw 'Сборка или проверки завершились с ошибкой.' }
    $destination = Join-Path $PSScriptRoot 'dist'
    New-Item -ItemType Directory -Force -Path $destination | Out-Null
    Copy-Item -LiteralPath (Join-Path $stage 'app\build\outputs\apk\debug\app-debug.apk') -Destination (Join-Path $destination 'ScreenQR-0.1.0.apk') -Force
    $success = $true
    Write-Host 'Готово: dist\ScreenQR-0.1.0.apk'
} finally {
    Pop-Location
    $env:GRADLE_USER_HOME = $savedGradleHome
    $env:ANDROID_HOME = $savedAndroidHome
    $env:ANDROID_USER_HOME = $savedAndroidUser
    if ($success -and [IO.Path]::GetFullPath($stage).StartsWith($workBase + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $stage -Recurse -Force
    } elseif (-not $success) { Write-Warning "Проверка не завершена. Временные результаты: $stage" }
}

# 정식 앱(release APK)을 만든다. 서명 키가 없으면 처음 한 번 만든다.
# 키는 저장소 밖에 두고, 비밀번호는 어디에도 저장하지 않으므로 실행할 때마다 입력한다.
param([string]$KeyFile = "$env:USERPROFILE\ProjectTrace-key\release.jks")
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "$env:ProgramFiles\Android\Android Studio\jbr" }
$keytool = "$jdk\bin\keytool.exe"
$apksigner = Get-ChildItem "$sdk\build-tools\*\apksigner.bat" | Sort-Object { [version]($_.Directory.Name -replace '-.*') } | Select-Object -Last 1
if (-not (Test-Path $keytool)) { throw "JDK를 찾을 수 없습니다: $jdk" }
if (-not $apksigner) { throw "Android SDK build-tools를 찾을 수 없습니다: $sdk" }
if ([IO.Path]::GetFullPath($KeyFile).StartsWith("$root\", 'OrdinalIgnoreCase')) { throw '서명 키는 프로젝트 폴더 밖에 두어야 합니다.' }

function Read-Secret($text) {
    $s = Read-Host $text -AsSecureString
    [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))
}

$oldJava = $env:JAVA_HOME; $oldSdk = $env:ANDROID_HOME; $given = $env:PT_KEY_PASSWORD
try {
    $env:JAVA_HOME = $jdk; $env:ANDROID_HOME = $sdk
    if (-not (Test-Path $KeyFile)) {
        Write-Host "서명 키를 새로 만듭니다: $KeyFile"
        Write-Host '키나 비밀번호를 잃어버리면 앱을 업데이트할 수 없습니다. 비밀번호를 먼저 적어 두세요.'
        if (-not $given) {
            $env:PT_KEY_PASSWORD = Read-Secret '새 비밀번호 (영문, 숫자, 기호 8자 이상)'
            if ($env:PT_KEY_PASSWORD -cne (Read-Secret '한 번 더 입력')) { throw '두 비밀번호가 다릅니다. 다시 실행하세요.' }
        }
        if ($env:PT_KEY_PASSWORD -notmatch '^[\x21-\x7E]{8,}$') { throw '비밀번호는 공백 없는 영문, 숫자, 기호 8자 이상이어야 합니다.' }
        New-Item -ItemType Directory -Force (Split-Path $KeyFile) | Out-Null
        & $keytool -genkeypair -keystore $KeyFile -storetype PKCS12 -alias release -keyalg RSA -keysize 3072 -validity 18250 -dname 'CN=ProjectTrace' -storepass:env PT_KEY_PASSWORD
        if ($LASTEXITCODE) { throw '서명 키를 만들지 못했습니다.' }
    } elseif (-not $given) { $env:PT_KEY_PASSWORD = Read-Secret '서명 키 비밀번호' }

    # 빌드보다 먼저 확인해 비밀번호가 틀리면 바로 멈춘다.
    & $keytool -list -keystore $KeyFile -alias release -storepass:env PT_KEY_PASSWORD | Out-Null
    if ($LASTEXITCODE) { throw '비밀번호가 맞지 않습니다.' }

    & "$root\gradlew.bat" -p $root testDebugUnitTest assembleRelease
    if ($LASTEXITCODE) { throw '시험이나 빌드가 실패했습니다.' }

    $out = "$root\app\build\outputs\apk\release"
    $meta = (Get-Content "$out\output-metadata.json" -Raw | ConvertFrom-Json).elements[0]
    $apk = "$out\ProjectTrace-$($meta.versionName).apk"
    & $apksigner.FullName sign --ks $KeyFile --ks-key-alias release --ks-pass env:PT_KEY_PASSWORD --out $apk "$out\$($meta.outputFile)"
    if ($LASTEXITCODE) { throw '서명하지 못했습니다.' }
    & $apksigner.FullName verify --print-certs $apk
    if ($LASTEXITCODE) { throw '서명을 확인하지 못했습니다.' }
    Write-Host "`n완료: $apk (versionCode $($meta.versionCode))"
} finally {
    $env:JAVA_HOME = $oldJava; $env:ANDROID_HOME = $oldSdk; $env:PT_KEY_PASSWORD = $given
}

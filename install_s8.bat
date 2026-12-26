@echo off
chcp 65001 >nul
echo ==================================================
echo   학습사전 (WordKiosk) 갤럭시 S8 자동 설치 스크립트
echo ==================================================
echo.

echo [1/4] GitHub에서 최신 APK 내려받는 중...
git pull origin main
if errorlevel 1 (
    echo [경고] git pull 실패 - 로컬에 있는 APK로 계속 진행합니다.
)
echo.

echo [2/4] 연결된 안드로이드 기기 확인 중...
where adb >nul 2>&1
if errorlevel 1 (
    echo [오류] adb가 설치되어 있지 않습니다.
    echo PowerShell에서 아래 명령어로 설치 후 다시 실행해 주세요:
    echo   winget install Google.PlatformTools
    pause
    exit /b 1
)
adb devices
echo.
echo 위 목록에 기기가 'device' 상태로 표시되어 있어야 합니다.
echo (unauthorized로 뜨면 폰 화면에서 'USB 디버깅 허용'을 눌러주세요)
pause

echo.
echo [3/4] APK 설치 중...
adb install -r releases\WordKiosk-v1.0.0.apk
if errorlevel 1 (
    echo [오류] APK 설치에 실패했습니다. USB 연결과 디버깅 허용을 확인해 주세요.
    pause
    exit /b 1
)
echo APK 설치 완료!
echo.

echo [4/4] 완전 잠금(Device Owner) 활성화 중...
adb shell dpm set-device-owner com.wordkiosk.dict/.KioskDeviceAdminReceiver
echo.
echo ==================================================
echo 완료! 폰에서 '학습사전' 앱을 실행하면 완전 잠금이 시작됩니다.
echo (이미 Device Owner가 설정된 상태라면 위 메시지는 무시하셔도 됩니다.)
echo 관리자 메뉴: 상단 제목 5회 탭 / 초기 PIN: 1234
echo ==================================================
pause

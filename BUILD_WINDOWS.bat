@echo off
cd /d "%~dp0"
where gradle >nul 2>nul
if errorlevel 1 (
  echo Install JDK 21 and Gradle 8.14.3, or use the GitHub Actions workflow.
  pause
  exit /b 1
)
call gradle --no-daemon --stacktrace clean build
if errorlevel 1 (
  echo Build failed. Read the Gradle errors above.
  pause
  exit /b 1
)
echo JAR is in build\libs
pause

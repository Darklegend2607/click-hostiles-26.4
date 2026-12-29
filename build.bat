@echo off
echo Building ClickHostiles for Minecraft 26.4...
call gradlew.bat build
echo.
echo If you see BUILD SUCCESSFUL, the mod is in build\libs
echo Use clickhostiles-1.1.0-26.4.jar (NOT -sources).
pause

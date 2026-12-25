@echo off
chcp 65001 >nul
echo ============================================
echo  SiegeKills wird gebaut (JAR erstellen)
echo ============================================
echo.

where mvn >nul 2>nul
if errorlevel 1 (
    echo FEHLER: Maven wurde nicht gefunden.
    echo Installiere Maven von https://maven.apache.org/download.cgi
    echo und starte diese Datei danach noch einmal.
    pause
    exit /b 1
)

call mvn -q clean package
if errorlevel 1 (
    echo.
    echo FEHLER beim Bauen. Bitte die Meldung oben schicken.
    pause
    exit /b 1
)

echo.
echo FERTIG! Die fertige Datei liegt hier:
echo    %CD%\target\SiegeKills.jar
echo Kopiere sie in den plugins-Ordner deines Servers.
pause

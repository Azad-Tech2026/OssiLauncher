@echo off
chcp 65001 >nul
title Ossi Launcher - Einrichtung
cd /d "%~dp0"
if not exist adb.exe (
  echo adb.exe fehlt. Lege diese Datei in den Ordner "platform-tools" von Google.
  pause & exit /b
)
set IP=%1
if "%IP%"=="" set /p IP=IP-Adresse vom Fire TV (siehe Fernseher): 
adb connect %IP%:5555
echo.
echo Am Fernseher erscheint jetzt "USB-Debugging zulassen?" - "Immer erlauben" waehlen und OK druecken.
echo Danach hier eine Taste druecken.
pause >nul
set A=adb -s %IP%:5555 shell
%A% appops set com.ossi.launcher SYSTEM_ALERT_WINDOW allow
%A% settings put secure enabled_accessibility_services com.ossi.launcher/com.ossi.launcher.HomeWatchService
%A% settings put secure accessibility_enabled 1
%A% appops set com.ossi.launcher REQUEST_INSTALL_PACKAGES allow
%A% pm grant com.ossi.launcher android.permission.ACCESS_FINE_LOCATION
%A% appops set com.ossi.launcher MANAGE_EXTERNAL_STORAGE allow
%A% appops set com.ossi.launcher GET_USAGE_STATS allow
adb disconnect %IP%:5555
echo.
echo Fertig! Die Home-Taste oeffnet jetzt Ossi Launcher.
pause

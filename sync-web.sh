#!/bin/sh
# Eine Quelle für alles: kopiert die Web-App in die Android- und iOS-Hülle
set -e
cd "$(dirname "$0")"
mkdir -p Android_APK_Projekt/app/src/main/assets iOS_Projekt/www
cp 1312er-BRETT-PRO-X.html Android_APK_Projekt/app/src/main/assets/index.html
cp 1312er-BRETT-PRO-X.html iOS_Projekt/www/index.html

#!/bin/sh
# Kopiert die eine Web-Quelle in die Android- und iOS-Hülle
set -e
cd "$(dirname "$0")"
mkdir -p android/app/src/main/assets/www ios/www
cp web/index.html web/version.json android/app/src/main/assets/www/
cp web/index.html web/version.json ios/www/

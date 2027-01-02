#!/bin/sh
# Trägt die Version in die Web-Quelle ein (Android, iOS und Windows lesen sie von dort): sh set-version.sh 1.0.1
set -e
cd "$(dirname "$0")"
V="$1" perl -pi -e "s/^const VERSION='[^']*'/const VERSION='\$ENV{V}'/" web/index.html
V="$1" perl -pi -e 's/"version":"[^"]*"/"version":"$ENV{V}"/' web/version.json
grep -q "^const VERSION='$1'" web/index.html && grep -q "\"version\":\"$1\"" web/version.json && echo "Version $1"

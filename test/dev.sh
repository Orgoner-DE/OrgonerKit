#!/bin/bash
# Stellt aus Quellen einen startbaren Ordner fuer Electron zusammen: test/dev.sh <Ziel>
set -e; cd "$(dirname "$0")/.."; node tools/build-web.mjs >/dev/null; mkdir -p "$1"; cp windows/*.js windows/package.json windows/icon.ico "$1/"; rm -rf "$1/www"; cp -r www "$1/www"

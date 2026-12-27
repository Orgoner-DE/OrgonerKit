#!/bin/bash
# Baut das Windows-Setup unter Linux. ELECTRON=<electron-vX-win32-x64.zip> PROBE=<Probe.exe>
set -euo pipefail; cd "$(dirname "$0")"; V=$(node -p "JSON.parse(require('fs').readFileSync('../package.json')).version"); D=build/app; rm -rf build; mkdir -p $D ../dist; unzip -q "$ELECTRON" -d $D; mv $D/electron.exe $D/DeskBlick.exe; rm -f $D/resources/default_app.asar; mv $D/LICENSE $D/LICENSE.electron.txt
for l in $D/locales/*.pak; do case "$l" in */de.pak|*/en-US.pak) ;; *) rm "$l";; esac; done
node pack.mjs $D/DeskBlick.exe icon.ico $V; A=$D/resources/app; mkdir -p $A $D/resources/probe; cp main.js share.js state.js config.js preload.js preload-caster.js package.json icon.ico $A/; sed -i "s/\"version\": \"[^\"]*\"/\"version\": \"$V\"/" $A/package.json; cp -r ../www $A/www; cp "$PROBE" $D/resources/probe/Probe.exe
makensis -V2 -INPUTCHARSET UTF8 -DVERSION=$V -DSRC=build/app -DICON=icon.ico -DOUT=../dist/DeskBlick-Setup-$V.exe setup.nsi; ls -la ../dist

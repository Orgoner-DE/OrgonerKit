#!/bin/bash
# Baut das Windows-Setup unter Linux. ELECTRON=<electron-vX-win32-x64.zip>
set -euo pipefail; cd "$(dirname "$0")"; V=$(node -p "require('../package.json').version"); D=build/app; rm -r build 2>/dev/null || true; mkdir -p $D ../dist; unzip -q "$ELECTRON" -d $D; mv $D/electron.exe $D/SchichtWerk.exe; rm $D/resources/default_app.asar; mv $D/LICENSE $D/LICENSE.electron.txt
for l in $D/locales/*.pak; do case "$l" in */de.pak|*/en-US.pak) ;; *) rm "$l";; esac; done
python3 - <<'P'
import cairosvg, io; from PIL import Image
im=Image.open(io.BytesIO(cairosvg.svg2png(url='../app/public/icon.svg',output_width=256,output_height=256))); im.save('build/icon.ico',sizes=[(s,s) for s in (16,24,32,48,64,128,256)])
P
node pack.mjs $D/SchichtWerk.exe build/icon.ico $V; mkdir -p $D/resources/app; cp main.js preload.js lan.js package.json build/icon.ico $D/resources/app/; sed -i "s/\"version\": \"[^\"]*\"/\"version\": \"$V\"/" $D/resources/app/package.json; cp -r ../www $D/resources/app/www; cp ../LICENSE $D/LICENSE.txt
makensis -V2 -INPUTCHARSET UTF8 -DVERSION=$V -DSRC=build/app -DICON=build/icon.ico -DOUT=../dist/SchichtWerk-Setup-$V.exe setup.nsi; ls -la ../dist

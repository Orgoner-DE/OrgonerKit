#!/bin/bash
# Neue Version bauen: ./release.sh 1.0.1 "Was ist neu"
set -e
cd "$(dirname "$0")"; V=$1; N=$2; [ -n "$V" ]; C=${V//./,},0
sed -i "s/const string Version = \"[^\"]*\"/const string Version = \"$V\"/" src/Program.cs
sed -i -E "s/^(FILEVERSION|PRODUCTVERSION) .*/\1 $C/; s/(\"(File|Product)Version\", )\"[^\"]*\"/\1\"$V\"/" res/app.rc
bash build.sh; rm -f 2H4Y-HomeCenter-Setup*.exe; (cd setup && makensis -V2 -DVERSION=$V setup.nsi); cp 2H4Y-HomeCenter-Setup-$V.exe 2H4Y-HomeCenter-Setup.exe
python3 - "$V" "$N" <<'P'
import sys,json,hashlib
f=f'2H4Y-HomeCenter-Setup-{sys.argv[1]}.exe'; json.dump({'version':sys.argv[1],'setup':f,'sha256':hashlib.sha256(open(f,'rb').read()).hexdigest(),'notes':sys.argv[2]},open('version.json','w'),ensure_ascii=False,indent=1)
P
cat version.json

#!/bin/bash
# Linux: mono-mcs, nsis, binutils-mingw-w64. WebView2-SDK-DLLs in $L
set -e
cd "$(dirname "$0")"; L=${L:-lib}; mkdir -p out
RES=""; for f in ui/*; do RES="$RES -resource:$f,ui.$(basename $f)"; done
W=""; if [ -f res/app.rc ]; then (cd res && x86_64-w64-mingw32-windres --preprocessor=gcc --preprocessor-arg=-E --preprocessor-arg=-xc --preprocessor-arg=-DRC_INVOKED -O res app.rc app.res); W="-win32res:res/app.res"; fi
mcs -sdk:4.6.2 -platform:x64 -target:${T:-winexe} -optimize+ -nologo -out:out/HomeCenter.exe $W $RES -r:$L/Microsoft.Web.WebView2.WinForms.dll -r:$L/Microsoft.Web.WebView2.Core.dll -r:System.Windows.Forms.dll -r:System.Drawing.dll -r:System.Web.Extensions.dll -r:System.Security.dll -r:System.Xml.dll -r:System.Core.dll src/*.cs
cp res/HomeCenter.exe.config out/; cp $L/Microsoft.Web.WebView2.*.dll out/; cp $L/WebView2Loader.dll out/

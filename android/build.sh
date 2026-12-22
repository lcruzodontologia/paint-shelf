#!/bin/bash
set -e
cd "$(dirname "$0")"
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
J=/usr/lib/jvm/java-17-openjdk-amd64/bin
rm -rf build assets && mkdir -p build/classes assets
cp ../src/paints.json ../src/spectral.js ../src/paint-data-license.txt assets/
cp ../vendor/zxing.js assets/zxing.js
python3 - <<'PY'
s=open('../src/index.html').read()
def R(a,b):
    global s
    assert s.count(a)==1,a; s=s.replace(a,b)
R('https://cdn.jsdelivr.net/npm/@zxing/library@0.21.3/umd/index.min.js','zxing.js')
R("    window.claude?.use('downloads')","    if(window.AndroidApp){dl={save:async({filename,data})=>AndroidApp.save(filename,data)};render()}\n    window.claude?.use('downloads')")
if not s.lstrip().lower().startswith('<!doctype'):
    s='<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"></head><body>\n'+s+'\n</body></html>'
open('assets/index.html','w').write(s)
PY
python3 - <<'PY'
import json,hashlib
files={n:hashlib.sha256(open('assets/'+n,'rb').read()).hexdigest() for n in ['index.html','paints.json','spectral.js','zxing.js','paint-data-license.txt']}
json.dump({'version':int(open('VERSION').read()),'minNative':2,'files':files},open('assets/version.json','w'),indent=1)
PY
aapt2 compile --dir res -o build/res.zip
aapt2 link -o build/base.apk -I $JAR --manifest AndroidManifest.xml -A assets build/res.zip
$J/javac -encoding utf-8 -nowarn -source 8 -target 8 -bootclasspath $JAR:/usr/lib/jvm/java-17-openjdk-amd64/jre/lib/rt.jar -d build/classes src/app/paintshelf/*.java
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/classes
(cd build && zip -q base.apk classes.dex)
zipalign -f 4 build/base.apk build/aligned.apk
[ -f release.keystore ] || $J/keytool -genkeypair -keystore release.keystore -storepass paintshelf -keypass paintshelf -alias ps -keyalg RSA -keysize 2048 -validity 10000 -dname CN=PaintShelf
apksigner sign --ks release.keystore --ks-pass pass:paintshelf --out PaintShelf.apk build/aligned.apk
apksigner verify PaintShelf.apk && ls -l PaintShelf.apk

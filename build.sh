#!/usr/bin/env bash
set -euo pipefail

project_dir=$(cd -- "$(dirname -- "$0")" && pwd)
cd "$project_dir"
: "${ANDROID_JAR:?Set ANDROID_JAR to the Android SDK android.jar}"
: "${AAPT2:?Set AAPT2 to the aapt2 executable}"
: "${R8_JAR:?Set R8_JAR to the D8/R8 distribution JAR}"
: "${XPOSED_API:?Set XPOSED_API to classes.jar from libxposed api 102.0.0}"
: "${XPOSED_SERVICE:?Set XPOSED_SERVICE to classes.jar from libxposed service 102.0.0}"
: "${XPOSED_INTERFACE:?Set XPOSED_INTERFACE to classes.jar from libxposed interface 102.0.0}"
: "${ANDROIDX_ANNOTATION:?Set ANDROIDX_ANNOTATION to the androidx annotation-jvm JAR}"
: "${SIGNING_DIR:?Set SIGNING_DIR to the directory containing private.pem and certificate.der}"
version=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$project_dir/src/main/AndroidManifest.xml")
output=${OUTPUT:-"$project_dir/out/PixelStatusIcons-Lab-v$version.apk"}
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/classes" "$work/dex" "$(dirname -- "$output")"
python tools/build_art.py "$work"
find src/main/java -type f -name '*.java' | sort > "$work/sources"
printf '%s\n' "$work/BatteryVectors.java" "$work/NetworkVectors.java" >> "$work/sources"
java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -encoding UTF-8 \
    -classpath "$ANDROID_JAR:$XPOSED_API:$XPOSED_SERVICE:$XPOSED_INTERFACE:$ANDROIDX_ANNOTATION" \
    -d "$work/classes" @"$work/sources"

"$AAPT2" compile --dir "$work/res" -o "$work/res.zip"
"$AAPT2" link -I "$ANDROID_JAR" --manifest src/main/AndroidManifest.xml \
    -A "$work/assets" --min-sdk-version 31 --target-sdk-version 35 \
    -o "$work/resources.apk" "$work/res.zip"

python - "$work" <<'PY'
from pathlib import Path
from sys import argv
from zipfile import ZipFile, ZIP_DEFLATED

work = Path(argv[1])
with ZipFile(work / 'classes.jar', 'w', ZIP_DEFLATED) as out:
    for file in sorted((work / 'classes').rglob('*.class')):
        out.write(file, file.relative_to(work / 'classes').as_posix())
PY

java -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 31 --lib "$ANDROID_JAR" \
    --classpath "$XPOSED_API" --classpath "$ANDROIDX_ANNOTATION" \
    --output "$work/dex" "$work/classes.jar" "$XPOSED_SERVICE" "$XPOSED_INTERFACE"

python - "$work" "$output" "$SIGNING_DIR" <<'PY'
from pathlib import Path
from struct import pack
from sys import argv
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED, ZIP_STORED

from sign_apk import initialize_key, sign, verify

work, output, signing = map(Path, argv[1:])
for name in ('private.pem', 'certificate.der'):
    if not (signing / name).is_file():
        raise SystemExit('A signing key and certificate are required')
with ZipFile(work / 'resources.apk') as source, ZipFile(work / 'unsigned.apk', 'w') as out:
    for info in source.infolist():
        data = source.read(info)
        entry = ZipInfo(info.filename)
        entry.compress_type = info.compress_type
        if entry.compress_type == ZIP_STORED:
            padding = -(out.fp.tell() + 30 + len(entry.filename.encode('utf-8'))) % 4
            if padding:
                entry.extra = pack('<HH', 0xD935, padding) + bytes(padding)
        out.writestr(entry, data)
    for file in sorted((work / 'dex').glob('classes*.dex')):
        out.writestr(ZipInfo(file.name), file.read_bytes(), compress_type=ZIP_DEFLATED)
    root = Path('src/main/resources')
    for file in sorted(root.rglob('*')):
        if file.is_file():
            out.writestr(ZipInfo(file.relative_to(root).as_posix()), file.read_bytes(), compress_type=ZIP_DEFLATED)
key, certificate = initialize_key(signing)
apk = sign((work / 'unsigned.apk').read_bytes(), key, certificate)
verify(apk)
output.write_bytes(apk)
print(output)
PY

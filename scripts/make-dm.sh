#!/bin/sh
# Crea il profilo di compilazione (.dm) da allegare alla release accanto all'APK: con quello,
# l'aggiornamento dall'app installa TiVì già compilata (Android 12+), senza ore di avvio lento.
# Uso: scripts/make-dm.sh dist/TiVi-0.4.7.apk   → dist/TiVi-0.4.7.dm
set -e
apk="$1"
[ -f "$apk" ] || { echo "Uso: $0 file.apk" >&2; exit 1; }
profgen=$(ls "${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"/cmdline-tools/*/bin/profgen | head -1)
"$profgen" extractProfile -a "$apk" -odm "${apk%.apk}.dm" -pf v0_1_5_s
echo "${apk%.apk}.dm"

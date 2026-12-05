#!/usr/bin/env bash
# Descarga el SDK oficial de Veepoo (el que usa HBand) y copia las librerias
# necesarias en app/libs y app/src/main/jniLibs.
# Repo: https://github.com/HBandSDK/Android_Ble_SDK (licencia Apache-2.0)
set -euo pipefail

SDK_REPO="https://github.com/HBandSDK/Android_Ble_SDK"
SDK_COMMIT="2ea6d1db48dd738e480157047fb4b10193948db0"   # version fijada y probada

cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

echo "Descargando SDK de Veepoo (${SDK_COMMIT:0:7})..."
git -C "$TMP" init -q
git -C "$TMP" remote add origin "$SDK_REPO"
git -C "$TMP" fetch -q --depth 1 origin "$SDK_COMMIT"
git -C "$TMP" checkout -q FETCH_HEAD

SRC="$TMP/android_sdk_source"
rm -rf app/libs app/src/main/jniLibs
mkdir -p app/libs app/src/main/jniLibs

# Nombres fijos para que el build no dependa de la version
cp "$SRC/jar_core/vpprotocol-"*.aar       app/libs/vpprotocol.aar
cp "$SRC/jar_core/vpbluetooth-"*.aar      app/libs/vpbluetooth.aar
cp "$SRC/jar_core/JL_Watch_"*.aar         app/libs/jl_watch.aar
cp "$SRC/jar_core/jl_rcsp_"*.aar          app/libs/jl_rcsp.aar
cp "$SRC/jar_core/jl_bt_ota_"*.aar        app/libs/jl_bt_ota.aar
cp "$SRC/jar_core/BmpConvert_"*.aar       app/libs/bmp_convert.aar
cp "$SRC/jar_core/abpartool-"*.aar        app/libs/abpartool.aar
cp "$SRC/jar_base/gson-"*.jar             app/libs/gson.jar
cp "$SRC/jar_base/libcomx-"*.jar          app/libs/libcomx.jar
cp "$TMP/LICENSE"                         app/libs/LICENSE-VeepooSDK.txt

for abi in arm64-v8a armeabi-v7a; do
  mkdir -p "app/src/main/jniLibs/$abi"
  cp "$SRC/jniLibs/$abi/"*.so "app/src/main/jniLibs/$abi/"
done

echo "Listo: SDK copiado en app/libs y app/src/main/jniLibs"

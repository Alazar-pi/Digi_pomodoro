#!/usr/bin/env bash
# Existing beta.2 APK and proposed APK. Fail if the update would be a second installation
# or a mismatched signing certificate. No private key needed for this check.
set -euo pipefail
[[ $# == 2 ]] || { echo "Uso: $0 beta2.apk Digi.apk" >&2; exit 1; }
old=$1 new=$2
command -v apksigner >/dev/null
command -v aapt2 >/dev/null
signers() {
  apksigner verify --print-certs "$1" | sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' | sort
}
pkg() { aapt2 dump badging "$1" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -1; }
version() { aapt2 dump badging "$1" | sed -n "s/^package:.*versionCode='\([0-9]*\)'.*/\1/p" | head -1; }
s1=$(signers "$old"); s2=$(signers "$new")
[[ -n "$s1" && "$s1" == "$s2" ]] || { echo "Firma incompatible" >&2; exit 1; }
p1=$(pkg "$old"); p2=$(pkg "$new")
[[ "$p1" == "com.francorolhaiser.digipomodoro.v06betapreview" && "$p1" == "$p2" ]] || { echo "Paquete incompatible" >&2; exit 1; }
v1=$(version "$old"); v2=$(version "$new")
[[ "$v1" =~ ^[0-9]+$ && "$v2" =~ ^[0-9]+$ && "$v2" -gt "$v1" ]] || { echo "Versión no incremental" >&2; exit 1; }
aapt2 dump badging "$new" | grep -q "^application-label:'Digi'$" || { echo "Etiqueta distinta de Digi" >&2; exit 1; }
echo "APK de actualización compatible: paquete, firma, versión y nombre comprobados. Prueba física pendiente."

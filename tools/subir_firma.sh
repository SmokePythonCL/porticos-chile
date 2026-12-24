#!/usr/bin/env bash
# Guarda la clave de firma como secretos del repo en GitHub, para que la publicación automática pueda firmar el APK.
# Lee la clave de android-app/release.jks y las contraseñas de ~/.gradle/gradle.properties. No muestra ninguna.
set -euo pipefail
cd "$(dirname "$0")/.."
props="$HOME/.gradle/gradle.properties"
repo=$(gh repo view --json nameWithOwner --jq .nameWithOwner)
value() { sed -n "s/^PORTICOS_$1=//p" "$props" | tail -1 | tr -d '\r\n'; }
for name in KEYSTORE_PASSWORD KEY_PASSWORD; do
  [ -n "$(value $name)" ] || { echo "Falta PORTICOS_$name en $props"; exit 1; }
done
[ -f android-app/release.jks ] || { echo "Falta android-app/release.jks"; exit 1; }
read -rp "¿Guardar la clave de firma en los secretos de $repo? [s/N] " ok
[ "$ok" = s ] || exit 0
base64 -w0 android-app/release.jks | gh secret set KEYSTORE_BASE64 --repo "$repo"
for name in KEYSTORE_PASSWORD KEY_PASSWORD; do value $name | gh secret set "$name" --repo "$repo"; done
echo "Listo. Para publicar: git tag v2.1.0 && git push origin v2.1.0"

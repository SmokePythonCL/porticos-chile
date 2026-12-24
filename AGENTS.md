# Pórticos Chile

App Android (Kotlin + Compose) que calcula el costo de TAG y peajes de una ruta en Chile y los detecta en vivo con una burbuja sobre Google Maps.

## Reglas
- **No inventar tarifas ni horarios.** Cada valor cita su fuente oficial. Si falta, la app lo dice.
- Manda el tarifario de la concesionaria; el del MOP es el respaldo.
- El rumbo de un pórtico sale de la geometría de su vía en OSM, nunca de su nombre.
- Sin claves de API ni servicios pagados.
- La firma se lee de `~/.gradle/gradle.properties` (`PORTICOS_KEYSTORE_PASSWORD`, `PORTICOS_KEY_PASSWORD`) y de `android-app/release.jks`. Nada de secretos en el repo.

## Comandos
- App: `cd android-app && ./gradlew test assembleDebug`
- Datos: `python3 tools/fetch_osm.py`, `python3 tools/parse_tariffs.py`, `python3 tools/build_catalog.py`
- Vigilancia: `python3 tools/check_sources.py` (semanal en GitHub Actions). Tras cargar un cambio, correrlo con `--update`.

## Agregar un tarifario nuevo
1. Urbanas: agregar el PDF a `DOCS` en `tools/parse_tariffs.py` y verificar sus columnas a la vista.
2. Interurbanas: crear `data/tariffs/interurbanas/<vigente-desde>.json`. La punta va en `peaks` (fin de semana, temporada, fin de semana largo) o `slots` (por día); si falta el horario, la app lo avisa sola.
3. Lateral gratis tras un troncal: `free_lateral` del tarifario, solo si la concesionaria lo publica.
4. Sin TAG: recargo en `no_tag_*` del tarifario y forma de pago en `data/no_tag.json`.
5. Correr `build_catalog.py`. Los períodos anteriores se conservan: la app elige por fecha.

## Captura desde Google Maps
- `capture/DirectionsScreen.kt` lee la pantalla por identificadores, no por textos. Si Maps cambia, se arregla ahí y se actualiza su test.
- Solo se muestra un total si la distancia calza con la de Maps. No relajar esa comprobación.
- Al probarla, no usar `uiautomator dump`: desconecta los servicios de accesibilidad.

## Publicar una versión
1. Una sola vez: `tools/subir_firma.sh` guarda la firma en los secretos del repo.
2. `git tag v2.1.0 && git push origin v2.1.0`. La versión sale de la etiqueta y el APK queda en Releases.

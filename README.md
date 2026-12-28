# Pórticos Chile

Cuánto vas a pagar de TAG y peajes antes de salir, y cuánto llevas mientras manejas. App para Android, gratis, sin publicidad ni cuentas.

<img src="docs/img/ruta.png" width="260" alt="Ruta de Santiago a Valparaíso con 5.400 pesos en peajes, el costo según la hora de salida y el detalle de cada cobro"> <img src="docs/img/mapa.png" width="260" alt="Mapa con la ruta y sus dos peajes marcados">

- **Antes de salir:** busca un destino o comparte un lugar o una ruta desde Google Maps, con su inicio y sus paradas. Elige el día y la hora de salida. Ves el total, cada pórtico con su hora y tarifa, el costo según la hora de salida y una alternativa que evita peajes.
- **Mientras manejas:** una burbuja sobre tu app de mapas suma cada pórtico al cruzarlo.
- **Desde Google Maps (opcional):** la burbuja se abre sola al iniciar un viaje, o con el precio al pedir indicaciones en auto.
- **Después:** los cobros quedan por mes y se exportan a CSV.

Las tarifas salen de los tarifarios oficiales. Cuando falta una o un horario no está publicado, la app lo dice en vez de inventarlo.

## Instalar

1. Baja el archivo `arm64-v8a` desde [Releases](../../releases). Si no instala, usa `universal`.
2. Ábrelo y permite instalar desde esa fuente.
3. Para recibir las versiones nuevas, agrega este repo en [Obtainium](https://obtainium.imranr.dev/).

Abrir la burbuja desde Google Maps usa acceso a notificaciones (al iniciar un viaje) o accesibilidad (al pedir indicaciones). En apps instaladas fuera de Play, Android puede bloquearlos: abre la información de la app, menú de tres puntos, **Permitir ajustes restringidos**.

Con el teléfono bloqueado, por ejemplo en Android Auto, la pantalla se enciende un instante al empezar el viaje: Android exige algo a la vista para usar el GPS. No se desbloquea.

Con la **Protección avanzada** de Android no se puede instalar ni actualizar un APK de fuera de Play, y en Android 17 tampoco usar el permiso de accesibilidad.

## Privacidad

No hay servidor propio, cuentas ni estadísticas. Tus gastos, tu vehículo y tus lugares se guardan en el teléfono. Para funcionar, la app consulta estos servicios:

| Servicio | Recibe |
|---|---|
| Nominatim y Photon | El texto que buscas y tu zona aproximada |
| OSRM y Valhalla | Los puntos de partida y destino |
| OpenFreeMap | La zona del mapa que miras |

Las dos opciones de Google Maps vienen apagadas. La de indicaciones solo ve esa app: lee el destino y la distancia, y no los guarda. La de viajes tiene acceso a notificaciones: Android le bloquea las conversaciones, pero le entrega avisos de otras apps. La app los descarta sin leer su contenido; no guarda ni envía ninguno.

## Límites conocidos

- Los montos son una referencia. Manda la boleta de la concesionaria.
- Con vías paralelas a menos de 25 m, el GPS puede confundir la caletera con la autopista.
- Sin ruta calculada, un corte de GPS en un túnel puede dejar cobros fuera; la burbuja lo avisa. Con ruta, se deducen y quedan como estimados.
- El peaje lateral gratis tras pagar un troncal se descuenta dentro del mismo viaje donde encontré la regla publicada: Ruta 68, Ruta 57 y los tramos Santiago–Talca, Talca–Chillán y Collipulli–Temuco de Ruta 5 Sur.
- Si Google cambia la pantalla de Maps, la burbuja deja de mostrar el total por adelantado, pero sigue contando en vivo.

## Compilar

Requiere JDK 17 y Android SDK 36.

```bash
cd android-app && ./gradlew test assembleDebug
```

Cómo se arman y actualizan las tarifas: [AGENTS.md](AGENTS.md).

## Fuentes y licencia

- Código: [GPL-3.0](LICENSE).
- Pórticos, plazas y vías: © colaboradores de [OpenStreetMap](https://www.openstreetmap.org/copyright), licencia [ODbL](https://opendatacommons.org/licenses/odbl/). Aplica a `data/osm_tolls.json`, al catálogo que se genera de él y a las rutas de prueba.
- Tarifas: concesionarias y [MOP Concesiones](https://concesiones.mop.gob.cl/peajes-y-porticos/). Cada archivo de `data/tariffs/` cita su documento.
- Mapa: [OpenFreeMap](https://openfreemap.org/) con MapLibre.

Proyecto independiente. No está afiliado al MOP, a las concesionarias ni a Google; sus nombres se usan solo para identificar autopistas y apps.

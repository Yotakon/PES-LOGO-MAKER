# PES Logo Maker (Android)

App en Kotlin (Jetpack Compose) para crear emblemas y logos para PES sin estirar la imagen y teniendo en cuenta el
estiramiento del HUD. Genera PNG indexados que PES Fan Editor acepta para meterlos en el option file.

Este repositorio contiene solo esta app. Licencia Apache 2.0 (`LICENSE`, `NOTICE`).

## Qué hace

1. Eliges una imagen (PNG, JPG, WebP…).
2. Ajustas el logo: estiramiento del HUD, ajuste, fondo, margen y colores.
3. Ves el resultado exacto del PNG (con la paleta ya reducida) y cómo quedaría estirado por el HUD.
4. Guardas **solo el tamaño marcado** (512, 256, 128, 64, 32 o 16) como `nombre_<tamaño>.png`, en el archivo que elijas con el selector del sistema.

### Sin estiramiento

La imagen se escala con la misma proporción en horizontal y vertical y el sobrante queda transparente
("Entero"). "Llenar" recorta lo que sobre en lugar de dejar bordes. "Recortar bordes transparentes" quita el margen
vacío del origen antes de ajustar, y "Quitar fondo liso" borra el fondo conectado a los bordes (como la varita mágica).

### Estiramiento del HUD

Si el juego estira la textura a lo ancho (HUD de 4:3 en pantalla 16:9, factor 4/3), el logo se dibuja ya estrechado
por ese factor dentro del cuadrado, de modo que al estirarse recupera su forma. Por ejemplo, un logo cuadrado con 16:9
ocupa 48×64 dentro de un lienzo de 64×64. Las opciones son Ninguno (×1), 16:9 (×1,33), 16:10 (×1,20) u otro factor
entre 1 y 2. La vista previa "En el HUD" muestra el resultado estirado.

### Formato y colores

Los límites salen del código de PES Fan Editor 5.08 (`FlagPanel`, `ImagePanel`, `Flags`, `Logos`), que importa PNG o
GIF **indexados**:

| Tamaño | Uso en PES Fan Editor 5 | Colores |
|---|---|---|
| 64×64 | Emblema de equipo | Hasta 128 (slot de 128 colores) o 16 (slot de 16 colores) |
| 32×32 | Logo de competición | Hasta 16 |
| 16×16 | Miniatura (el editor no la importa) | 16 |
| 128, 256, 512 | Sin slot en el option file de PES 5 | Los que elijas: 16, 128 o 256 |

- PNG de paleta; 4 bits por píxel con 16 colores o menos, 8 bits si no.
- Transparencia: solo el índice 0 (entrada de paleta con alfa 0). Si la imagen no tiene transparencia, se usan todos
  los colores.
- Reducción de colores por corte de mediana y refinado k-means ponderado por población, con tramado opcional.
- Reescalado bicúbico (Catmull-Rom) sobre canales premultiplicados. Medido frente a un dibujo vectorial de referencia, la
  versión 1.1.0 baja el error medio de 5,08 a 4,45 (0-255 por canal); con 16 colores baja entre 9 % y 21 %. En el emblema de prueba a 64×64 y 128
  colores el error ya está en el mínimo que permite la transparencia de 1 bit del formato.

La app no escribe en el option file: genera los PNG y los importas con PES Fan Editor (pestaña Emblems / Logos).

## Actualización automática

El botón de la flecha (arriba a la derecha) abre el diálogo de actualización. Al abrirse, la app consulta las publicaciones de `Yotakon/PES-PSP` (incluidas las prerelease; se cambia en `UpdateConfig`, en `app/src/main/java/com/peslogomaker/update/Updater.kt`) y busca una con tag
`pes-logo-maker-v<versión>` más nueva que la instalada. Si la hay, aparece un punto rojo sobre la flecha; el diálogo muestra las notas y el botón **Actualizar**:
descarga el APK, comprueba el MD5 de `md5.txt`, comprueba que la firma coincide con la de la app instalada y lo manda
a una sesión de instalación de Android. Android pide permiso la primera vez ("instalar apps desconocidas" para esta
app) y confirma la instalación. Tocar la flecha vuelve a buscar a mano.

## Firma

El APK de release va firmado con una clave propia (`signing/peslogomaker.jks`, **no está en el repositorio**).
Android solo instala una actualización firmada con la misma clave, así que **hay que conservar ese archivo y su
contraseña**: sin ellos no se pueden publicar versiones que se instalen encima de las anteriores.
`signing/keystore.properties.example` muestra el formato de `signing/keystore.properties`.

Huella SHA-256 del certificado: `6a5d639ed0a439ecb47eabb8eac4d6a572ea44328b201f23f2556f1c11a6e805`

## Compilar y publicar una versión

Requiere JDK 17 y el SDK de Android (plataforma 35).

```
./gradlew :app:assembleRelease      # app/build/outputs/apk/release/app-release.apk
```

Para publicar una versión nueva (las publicaciones salen como prerelease desde el workflow `Publicar APK`, en este repositorio):

1. Sube `versionCode` y `versionName` en `app/build.gradle.kts`.
2. Compila y copia el APK a `apk/PESLogoMaker-<versión>.apk` (borra el anterior).
3. Edita `apk/release.env` (`TAG="pes-logo-maker-v<versión>"`, `TITLE`) y `apk/NOTAS.md`.
4. Haz push a `main`. El workflow crea la publicación con el APK y `md5.txt`.

## Estructura

- `core/`: Kotlin puro, sin Android. Reescalado, reducción de colores, escritor de PNG indexado, comparación de versiones.
- `app/`: interfaz Compose, exportación (selector de carpetas del sistema) y actualizador (`update/`).

## Licencia

Apache License 2.0. Texto completo en `LICENSE`; el aviso de copyright está en `NOTICE`.

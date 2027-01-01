# PES Logo Maker (Android)

App en Kotlin (Jetpack Compose) para crear emblemas y logos para PES sin estirar la imagen y teniendo en cuenta el
estiramiento del HUD. Genera PNG indexados que PES Fan Editor acepta para meterlos en el option file.

Este repositorio contiene solo esta app. Licencia Apache 2.0 (`LICENSE`, `NOTICE`).

## Qué hace

1. Eliges una imagen (PNG, JPG, WebP…).
2. Ajustas el logo: estiramiento del HUD, ajuste, fondo, margen y colores.
3. Ves el resultado exacto del PNG (con la paleta ya reducida) y cómo quedaría estirado por el HUD.
4. Guardas **solo el tamaño marcado** (16, 32, 64, 128, 256 o 512) como `nombre_<tamaño>.png`, en el archivo que elijas con el selector del sistema.

### Tema de la app

En la esquina superior derecha, de izquierda a derecha:

- **Paleta** (solo con colores sólidos): abre la lista de colores del arcoíris (rojo, naranja, amarillo, verde, celeste, azul
  y violeta).
- **Brocha**: elige de dónde salen los colores. **Material You** (por defecto) usa los colores del móvil y se adapta al
  fondo de pantalla; requiere Android 12 o superior. **Colores sólidos** usa un color de la paleta. En Android 11 o
  anterior, Material You no está disponible y se usa el color sólido (rojo por defecto).
- **Sol o luna**: pasa entre modo claro y oscuro. El icono muestra el modo al que se cambia. Hasta que lo pulses, la app
  sigue el modo del sistema.

La elección se guarda en el móvil. Los colores sólidos se calculan con contraste suficiente para leer el texto (mínimo
4,5:1 en las combinaciones de color y modo).

### Carpeta completa

**Elegir carpeta** (debajo de *Elegir imagen*) procesa todas las imágenes de una carpeta de una vez:

1. Eliges la carpeta de origen. La app usa las imágenes de esa carpeta (PNG, JPG, WebP, BMP y GIF; no entra en subcarpetas)
   y enseña la primera como vista previa.
2. Ajustas las opciones y el tamaño. Valen para todas las imágenes.
3. Pulsas **Guardar** y eliges la carpeta de destino. Cada imagen se guarda como `nombre_<tamaño>.png` (por ejemplo
   `escudo_64.png`). Se ve el progreso y se puede cancelar. Si una imagen falla, las demás siguen y el resultado lista
   las que fallaron.

Conviene elegir un destino distinto del origen: si el destino es la misma carpeta, una segunda pasada volvería a procesar
los `_64.png` ya generados. Android no permite elegir algunas carpetas del sistema (la raíz de Descargas o
`Android/data`).

### Sin estiramiento

La imagen se escala con la misma proporción en horizontal y vertical y el sobrante queda transparente
("Entero"). "Llenar" recorta lo que sobre en lugar de dejar bordes. "Recortar bordes transparentes" quita el margen
vacío del origen antes de ajustar, y "Quitar fondo liso" borra el fondo conectado a los bordes (como la varita mágica).

### Centrado

El logo se centra solo en el lienzo (con el sobrante siempre par, para que no quede 1 px más a un lado). La sección
**Centrado** tiene una barra para **acercar el logo a su centro**: cada borde se mueve hacia dentro los píxeles que elijas,
así que el logo queda más pequeño y sigue centrado, con más espacio transparente alrededor. Los píxeles son los del tamaño
elegido: en 64×64, 4 px por lado dejan el logo en 56 px de alto. El máximo es un cuarto del lado (el logo queda a la mitad).
Se suma al **Margen** en %. Al cambiar de tamaño, el ajuste se escala en proporción, y vale para todas las imágenes al
procesar una carpeta.

### Estiramiento del HUD

Si el juego estira la textura a lo ancho (HUD de 4:3 en pantalla 16:9, factor 4/3), el logo se dibuja ya estrechado
por ese factor dentro del cuadrado, de modo que al estirarse recupera su forma. Por ejemplo, un logo cuadrado con 16:9
ocupa 48×64 dentro de un lienzo de 64×64. Las opciones son Ninguno (×1), 16:9 (×1,33), 16:10 (×1,20) u otro factor
entre 1 y 2. La vista previa "En el HUD" muestra el resultado estirado.

### Alfa suave (bordes sin dientes de sierra)

Los escudos y logos del juego llevan **alfa por entrada de paleta** (el escudo de 128 colores admite 256 entradas RGBA,
pero el juego usa las 128 primeras): los 30 escudos hechos en el editor del juego usan transparente + 6 pasos de alfa
(0, 42, 86, 128, 170, 213, 255). Un PNG con transparencia de 1 bit sale con escalones al reducirlo a 64×64.

La app cuantiza **color y alfa juntos**: reserva varios pasos de alfa para el borde (6 en 128 colores, 4 en 16) y
escribe el alfa de cada entrada en el `tRNS` del PNG. En un escudo típico de pocos colores caben todos; si hay muchos,
reduce los colores para dejar sitio al alfa. Los kits son opacos, así que no cambian.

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
- Reducción de colores por corte de mediana y refinado k-means ponderado por población, con tramado opcional. El tramado
  (Floyd-Steinberg) simula tonos intermedios con puntos y sirve en fotos y degradados con pocos colores; en escudos de colores
  planos solo añade ruido, por eso viene desactivado.
- Reescalado sobre canales premultiplicados, con filtro a elegir: **bicúbico** (Catmull-Rom, por defecto, más nítido) o
  **bilineal** (más suave). En las pruebas el bilineal tiene entre un 8 % y un 12 % menos de nitidez y un error entre un 4 % y
  un 16 % mayor en emblemas con bordes duros; en degradados suaves queda igual. Medido frente a un dibujo vectorial de referencia, la
  versión 1.1.0 baja el error medio de 5,08 a 4,45 (0-255 por canal); con 16 colores baja entre 9 % y 21 %. En el emblema de prueba a 64×64 y 128
  colores el error ya está en el mínimo que permite la transparencia de 1 bit del formato.

La app no escribe en el option file: genera los PNG y los importas con PES Fan Editor (pestaña Emblems / Logos).

## Pestaña Kits (PES 2011 PSP)

La app tiene dos pestañas: **Logos** y **Kits**. La de Kits lleva un kit al formato que usa PES 2011 de PSP en la
textura del uniforme (atlas de 512×256) y le aplica las **arrugas del propio juego**:

1. **Elegir imagen del kit**: un PNG de 512×256 (el formato del juego) o de 1024×512 (los kits de PC de PES 2011, que
   usan las mismas cuatro celdas al doble: se reducen solos).
2. La vista previa muestra el resultado y, si quieres, las **guías de las celdas** del atlas (camiseta, mangas,
   pantalón y medias). Fronteras medidas en el juego: `x = 303`, `y = 143`.
3. **Arrugas**: multiplica el kit por una máscara (conserva los colores y añade las sombras de la tela). Dos fuentes:
   **Del juego** (máscara de paso alto sacada de las texturas de PES 2011) o **Mi kit blanco** (un PNG con las arrugas,
   512×256 o 1024×512, que se usa como capa). Se ajustan el **Detalle** (paso alto: suave/medio/fino), la **Fuerza** y el
   **Tramado** (para que la paleta de 256 colores no saque bandas).
4. **Guardar PNG indexado**: `nombre.png` (ponle `shirt` o `all` si va al GDB de Kitserver11), con 256 colores como máximo.

El PNG se puede usar en el GDB de Kitserver11 (`GDB/uni/<equipo>/<pa|pb|ga|gb>/shirt.png`) o convertirlo a una entrada
`0TEXT.cpk` con `pes2011-ramdump/tools/kits/build_uni_2011.py`.

`arrugas_psp.png` no es código: es una máscara de sombras generada a partir de las texturas del PES 2011 del usuario
(no se distribuye ninguna textura del juego, solo el gris de las arrugas). Se genera con
`pes2011-ramdump/tools/kits/arrugas.py blanco --detalle 6 --clamp 26` (paso alto + mediana de 15 kits para quitar los
logos). Un kit blanco propio suele dar mejor resultado: sin fantasmas de patrocinadores.

El atlas, las arrugas y el formato están medidos del juego y documentados en el repositorio PES-PSP
(`kitserver11/docs/estructura-gdb.md`, `kitserver11/docs/atlas_kit.json`, `kitserver11/tools/atlas_kit.py` y
`pes2011-ramdump/tools/kits/arrugas.py`). La máscara va en `app/src/main/res/drawable-nodpi/arrugas_psp.png`.

## Actualizar la app

Cuando hay una release nueva aparece una **flecha** arriba, junto a los botones del tema. Al pulsarla, el navegador
descarga el APK; ábrelo para instalarlo encima de la versión anterior. La app solo usa internet para consultar la
última release y no instala nada por sí sola. Se conservan los ajustes mientras el APK esté firmado con la misma clave
(ver "Firma"). Android puede pedirte permiso para instalar desde el navegador o el gestor de archivos que uses.

## Firma

El APK de release va firmado con una clave propia (`signing/peslogomaker.jks`, **no está en el repositorio**).
Android solo instala una actualización firmada con la misma clave, así que **hay que conservar ese archivo y su
contraseña**: sin ellos no se pueden publicar versiones que se instalen encima de las anteriores.
`signing/keystore.properties.example` muestra el formato de `signing/keystore.properties`.

Huella SHA-256 del certificado: `6a5d639ed0a439ecb47eabb8eac4d6a572ea44328b201f23f2556f1c11a6e805`

## Compilar y publicar una versión

Requiere JDK 17 y el SDK de Android (plataforma 35). Compilación local:

```
./gradlew :app:assembleRelease      # app/build/outputs/apk/release/app-release.apk
```

### Publicar con GitHub Actions

El workflow `Release` compila el APK firmado y publica la release. No hay que subir ningún APK ni editar archivos:

1. Ve a **Actions > Release > Run workflow**.
2. Escribe la versión (`X.Y.Z`, por ejemplo `1.5.3`) y ejecútalo.

El workflow compila desde la rama elegida con `versionName` = la versión escrita y `versionCode` = `X*10000 + Y*100 + Z`
(1.5.3 da 10503), comprueba que el APK tiene esa versión y el certificado de la app, y publica la release
`pes-logo-maker-v<versión>` con `PESLogoMaker-<versión>.apk` y `md5.txt`. Las notas se generan a partir de los cambios
desde la release anterior. Las releases de otras versiones no se tocan; si ya existe la de esa versión, se reemplaza.

**Secretos necesarios** (Settings > Secrets and variables > Actions > New repository secret). Sin ellos el workflow falla
antes de compilar:

| Secreto | Contenido |
|---|---|
| `KEYSTORE_BASE64` | `signing/peslogomaker.jks` en base64: `base64 -w0 signing/peslogomaker.jks` (en macOS: `base64 -i signing/peslogomaker.jks`) |
| `KEYSTORE_PASSWORD` | `storePassword` de `keystore.properties` |
| `KEY_ALIAS` | `keyAlias` (normalmente `peslogomaker`) |
| `KEY_PASSWORD` | `keyPassword` |

Si el certificado del APK no coincide con la huella SHA-256 de la sección "Firma", el workflow no publica.

## Estructura

- `core/`: Kotlin puro, sin Android. Reescalado, reducción de colores, escritor de PNG indexado y el atlas de kit
  (`Kit.kt`: celdas 512×256 de PES 2011 PSP y multiplicación por la máscara de arrugas).
- `app/`: interfaz Compose y exportación (selector de archivos del sistema).

## Licencia

Apache License 2.0. Texto completo en `LICENSE`; el aviso de copyright está en `NOTICE`.

## Pestaña Logos P6PAK (PES6 RECOMP PSP)

La tercera pestaña edita el contenedor **`assets/logos.p6pak`** que usa el port nativo de PES 6 PSP
(`PES6-RECOMP-PSP`, `docs/80`). Es un P6PAK v1 con dos entradas `CREST`: el banco `.flg` de **64×64**
(banderas 0–114 y escudos 115–285) y el de **32×32**; el grupo «otros» (12 logos de competición) se
conserva intacto.

1. **Abrir logos.p6pak** (el archivo generado con `tools/logos_pack.py from-iso <ISO> assets/logos.p6pak`
   en el repo del port).
2. Elige una bandera o escudo en la rejilla (por id).
3. **Elegir imagen** (PNG/JPG/WebP), ajusta estiramiento HUD, Entero/Llenar, recorte y colores (16–255;
   con 128 basta para la paleta compartida) y pulsa **Aplicar al logo**. Se conservan los **pasos de
   alfa suave** de los bordes; opcionalmente puedes elegir una **imagen 32×32** propia para el banco
   pequeño (si no, se reduce la de 64×64).
4. **Guardar logos.p6pak**: reconstruye ambos bancos `.flg` y el P6PAK con CRC. Copia el archivo a
   `/storage/emulated/0/PES6Recomp/assets/logos.p6pak` (o `$PES6_IO_ROOT/assets/logos.p6pak` en
   escritorio).

Sustitución determinista, sin re-cuantizar todo el banco: los streams zlib y las entradas de paleta
usadas por los demás logos se conservan byte a byte; el logo nuevo usa coincidencias exactas RGBA y
solo huecos libres. Si la paleta compartida está llena (el banco de 32×32 usa las 255 entradas), solo
los píxeles del logo sustituido se asignan a la entrada RGBA más cercana, avisando en pantalla; ningún
otro logo ni byte de su paleta cambia (evita los colores raros/bordes verdes típicos de GGS). Cada
banco comparte **256 entradas** (índice 0 transparente → 255 RGBA útiles) con alfa por entrada (el
`.flg` guarda alfa 0..128 → alfa efectivo `min(255, 2*a)`). El contenedor pesa ~296 KB.

## Pestaña Botines (PES6 RECOMP PSP)

Crea y edita `boots.p6pak` (va en `PES6Recomp/assets/`). El botín es **de cada jugador, por su ID**
(como el `GDB/boots/map.txt` de Kitserver de PC): el PAK guarda una textura 256×128 y su mapa por
cada ID de jugador. Toca un jugador y pulsa **Elegir su botín (PNG 170×256)** para ponérselo o
cambiarlo; **Quitarle el botín** se lo quita. Los jugadores creados o que no salen en la lista se
buscan escribiendo su ID (1 a 8191).

**Importar `map.txt` (zip o carpeta)** lee el mapa de PC (`<id o nombre>,"archivo.png"`, con
comentarios `#`/`;`, comillas opcionales, rutas con `\` y codificación UTF-8 o Latin-1) y deja a
cada jugador con su propio PNG. **Exportar `map.txt` y PNG (zip)** devuelve un `GDB/boots` con
`boots/map.txt` y un PNG por jugador. Para que las líneas borradas desaparezcan, pulsa antes
**Empezar de cero**.

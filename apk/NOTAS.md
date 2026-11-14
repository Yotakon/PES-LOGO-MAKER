Primera versión. App Android (Kotlin) para crear emblemas y logos de PES sin estirar y con el estiramiento del HUD compensado.

- Guarda 512, 256, 128, 64, 32 y 16 px como PNG indexado, con el índice 0 transparente.
- 64×64 admite hasta 128 colores (o 16), 32×32 y 16×16 llevan 16. Es lo que acepta PES Fan Editor 5 (emblema 64×64, logo 32×32).
- Compensación del HUD: ninguno, 16:9 (×1,33), 16:10 (×1,20) u otro factor.
- Se actualiza sola: al abrirla busca una versión nueva en estas publicaciones y la instala encima (misma firma). Android pide permiso para instalar desde la app.
- Android 8.0 o superior. Firma SHA-256: `6a5d639ed0a439ecb47eabb8eac4d6a572ea44328b201f23f2556f1c11a6e805`

Sin probar en un dispositivo ni en la consola. Código en la rama `app-pes-logo-maker`.

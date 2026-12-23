# 🍊 Orange 3DS

Emulador de Nintendo 3DS para Android, del proyecto Orange de **zakponeck**
(vargvikernes05@gmail.com).

- Biblioteca Orange con búsqueda, favoritos, recientes y Continuar.
- Importa tus propios juegos **desencriptados** `.3ds`, `.cci`, `.cxi` o
  homebrew `.3dsx` (varios a la vez). Los `.cia` y juegos encriptados no
  cargan en esta versión.
- Doble pantalla vertical 400x480, toque directo en la pantalla inferior,
  Circle Pad, C-Stick, cruceta, A/B/X/Y, L/R/ZL/ZR, SELECT y START.
- Menú en partida con **↺ Reiniciar juego** visible y confirmación,
  10 estados guardables y salida.
- Resolución interna 1x nativa (recomendada en equipos modestos) o 2x.
- Solo **arm64-v8a, Android 10+ con OpenGL ES 3.2** (Azahar Android es
  64-bit). En un realme C75 (Mali-G52) espera juegos ligeros a 1x; los
  pesados pueden ir con bajones y calor. No es promesa de rendimiento.

**Sin juegos ni BIOS incluidos.** Cada quien importa sus propios archivos.
Proyecto sin afiliación con Nintendo.

## Núcleo y licencia

La emulación la hace **Azahar**, continuación abierta de **Citra**, en su
versión libretro oficial para Android arm64
(https://github.com/azahar-emu/azahar), bajo licencia **GPL-3.0 o
posterior**. `build.sh` descarga el núcleo del Release oficial fijado
(2127.1.1) e incluye su licencia en el APK. La app y el puente libretro
son código propio de zakponeck, publicados aquí. Detalle en
[`docs/LICENCIAS.md`](docs/LICENCIAS.md).

## Compilar

Requiere JDK 17, Android SDK 35/build-tools 35 y NDK r26:

```bash
export JAVA_HOME=/ruta/al/jdk17
export ANDROID_HOME=/ruta/al/sdk
export ANDROID_NDK_HOME=/ruta/al/ndk-r26
./build.sh
```

Compilador para GitHub Actions en `docs/build.yml` (copiar a
`.github/workflows/build.yml` en la web de GitHub): Actions →
«Compilar Orange 3DS» → Run workflow.

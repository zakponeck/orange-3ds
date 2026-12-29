# 🍊 Orange 3DS

Emulador de Nintendo 3DS para Android, del proyecto Orange de **zakponeck**
(vargvikernes05@gmail.com).

- Biblioteca Orange con búsqueda, favoritos, recientes y Continuar.
- Importa tus propios juegos **desencriptados** `.3ds`, `.cci`, `.cxi`,
  `.app`, `.zcci`, `.zcxi` o homebrew `.3dsx`/`.z3dsx` (varios a la vez,
  sin sobrescribir los ya importados). Los `.cia` y juegos encriptados no
  cargan en esta versión.
- Doble pantalla vertical 400x480, toque directo solo en la pantalla inferior,
  Circle Pad, C-Stick, cruceta, A/B/X/Y, L/R/ZL/ZR, SELECT y START.
- Menú en partida con **↺ Reiniciar juego** visible y confirmación,
  10 estados guardables y salida.
- Perfiles de rendimiento: **C75 recomendado 1x** (3DS original, menos
  calor), Equilibrado 1x (New 3DS) o Nitidez 2x; general o por juego
  (mantén presionado el juego).
- Portadas manuales desde imagen o en línea solo al tocar (miniaturas
  públicas de libretro; el nombre debe parecerse al de No-Intro).
- Captura PNG a `Pictures/Orange 3DS`, controles movibles, con tamaño y
  ocultables botón por botón por juego (Menú → Mover/ocultar controles), temas, estadísticas y logros
  locales, y respaldo ZIP de estados/configuración/portadas sin juegos.
- Buscar actualización solo al tocar (GitHub Releases). La red no se usa
  para nada más.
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

## Novedades v1.3.1

- **🔎 Búsqueda más ligera y sin acentos:** espera a que dejes de teclear para
  reconstruir la lista y «pokemon» encuentra «Pokémon».
- **🖼 Portadas ligeras:** antes cada tecla decodificaba cada portada a tamaño
  completo; ahora miniaturas muestreadas con caché acotada a 48.
- **Pulido:** un resultado tardío de red ya no abre un diálogo sobre una
  pantalla cerrada (eso podía cerrar la app).
- Misma firma: instala encima. Solo arm64, juegos desencriptados; compilado
  no es probado en el realme C75.

## Novedades v1.3.0

- Horizontal además de vertical: girar no reinicia el juego y los controles
  por defecto se reubican para cada orientación.
- Mover/ocultar controles: en edición, 🙈 Ocultar y toca botón por botón o
  palanca (el menú nunca se oculta); Restablecer también los vuelve a mostrar.
- Ajustes → 🧹 Liberar espacio: tamaños y borrado con confirmación de copias
  importadas, portadas, estados y caché. Azahar necesita ruta de archivo real,
  por eso importar copia el juego; reimportar el mismo archivo ya no duplica.
- Insets de barras del sistema, guarda anti doble apertura de menús y de
  doble lanzamiento, progreso al importar y fuera el botón muerto
  «Quitar portada (sin portada)».

## Novedades v1.2.0

- Optimización: los fotogramas repetidos ya no se repintan (menos GPU y
  calor), tamaño de ventana y uniforme del shader cacheados, audio por
  bloques con `memcpy` en vez de muestra a muestra, y `extractNativeLibs`
  desactivado (las librerías se mapean desde el APK, instalación más
  ligera).
- Ajustes → 🧩 Compatibilidad y arquitecturas: detecta Android/API,
  arquitecturas del equipo, OpenGL ES y RAM, recomienda perfil y lo
  aplica con un toque.
- Arquitecturas, honesto: el libretro oficial de Azahar para Android solo
  se publica en **arm64-v8a** (verificado en el Release 2127.1.1: no hay
  Android de 32 bits ni x86/x86_64; Azahar es 64-bit). No se agregan
  arquitecturas inexistentes.

## Novedades v1.1.1

- Ir a inicio/recientes ya no reinicia el juego: la ventana se desacopla
  y se vuelve a acoplar al regresar (mismo arreglo que Orange N64), con
  superficie mínima EGL mientras no hay ventana.
- Con el menú abierto o moviendo controles, volver de inicio ya no
  reanuda el juego detrás del menú.
- Botones: deslizar el dedo fuera suelta y volver a entrar pulsa, sin
  perder el multitáctil por puntero.

## Novedades v1.1.0

- Toque solo en la pantalla inferior; botones y sticks multitáctiles sin
  quedarse pegados (cada dedo se sigue por su identificador).
- C-Stick con recorrido útil amplio (~32dp; antes ~18dp).
- Audio que se calla al pausar/abrir el menú y cierre sin carreras;
  búfer de audio corto (~186 ms; antes ~1,5 s de latencia) y ritmo de
  fotogramas sin doble espera vsync+sleep.
- Cargar estado solo dice «cargado» si Azahar lo acepta de verdad.
- Importación atómica (temporal + renombrado, sin sobrescribir ni dejar
  corruptos), formatos `.app`/`.zcci`/`.zcxi`/`.z3dsx` anunciados,
  Continuar sin duplicar tarjeta y mensajes de biblioteca según búsqueda,
  favoritos o recientes.
- Sin permiso de vibración muerto; INTERNET solo al tocar portada en
  línea o buscar actualización. Firma v1+v2+v3 con el
  mismo certificado de siempre (instala encima de v1.0.0).

- Extras estilo Orange: portadas, captura PNG, controles movibles por
  juego, temas, estadísticas/logros locales, respaldo ZIP sin juegos,
  perfiles C75/Equilibrado/Nitidez y aviso de actualización al tocar.
  Fuera a propósito: trucos (el interfaz libretro de trucos de Azahar es
  un stub sin implementar; sería una opción muerta) y grabación GIF/MP4
  (codificar vídeo + audio con calor en equipos modestos no es seguro
  sin prueba en el teléfono).

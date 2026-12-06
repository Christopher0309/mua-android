# MUA Android

Port **no oficial** de *Marvel: Ultimate Alliance* (Xbox 360) para teléfonos Android, recompilado a código nativo
ARM64 con [ReXGlue](https://github.com/rexglue/rexglue-sdk) a partir del port de PC
[Marvel Ultimate Alliance Bundle Recompiled](https://github.com/saulob/marvel-ultimate-alliance-bundle-recompiled)
de saulob. No es un emulador: el juego corre como una app nativa con gráficos Vulkan.

> **No incluye ningún archivo del juego.** Necesitas tu propia copia de *Marvel: Ultimate Alliance* para Xbox 360.
> Este proyecto no está afiliado ni respaldado por Marvel, Activision ni sus titulares de derechos.

*English summary at the end.*

## Requisitos

- Android 10 o superior, procesador ARM64 y GPU con Vulkan 1.1.
- Probado en un teléfono con Snapdragon 8 Elite. En equipos menos potentes usa 30 FPS o una resolución menor.
- Tu copia del juego **extraída** (la carpeta que contiene `default.xex` junto a `z`, `movies`, `sounds`…), de la
  versión de EE. UU. (Media ID 26848425). La app comprueba que el `default.xex` sea el correcto:
  SHA-256 `44E5EEC135073224F2ABE09DEAEF765A6D130C81AA575D5C376338F470BEF92A`.

## Instalar

1. Descarga `mua-android-<versión>.apk` de la [última versión](../../releases/latest).
2. Ábrelo en el teléfono y permite instalar apps de esta fuente si Android lo pide.
3. Abre **MUA Android**, toca *Elegir carpeta* y selecciona la carpeta de tu juego extraído. Se copia una sola vez.

## Funciones

- Controles táctiles con el estilo del juego (se pueden mover y cambiar de tamaño) y soporte de mando.
- 30 FPS (original), 60 FPS, *60 adaptable* (baja a 30 si el teléfono se calienta) y *60 estable*.
- Pantalla completa 21:9, escalado AMD FSR 1, filtro anisotrópico y texto en HD.
- Textos en inglés o italiano (los dos idiomas del disco).
- Trucos opcionales: vida y energía infinitas, turbo de ataque y más créditos.
- Exportar e importar las partidas guardadas en un `.zip`.
- Optimizado para gastar menos batería y calentar menos (el limitador de cuadros del juego duerme en vez de ocupar
  un núcleo entero).

## Actualizar

Menú (botón Atrás) › Ajustes › **Buscar actualización**. Si hay una versión nueva, se descarga de las
[versiones publicadas](../../releases) de este repositorio y se instala sola. Tus partidas y ajustes se conservan.

## ¿Es seguro?

- **Todo el código es público** en este repositorio: puedes revisar exactamente qué hace la app.
- **Permisos** que pide y para qué:
  - `INTERNET`: solo para preguntar a GitHub por la última versión de este repositorio y descargarla. No se envía
    ningún dato tuyo ni de tu teléfono.
  - `REQUEST_INSTALL_PACKAGES`: para instalar esas actualizaciones.
  - `VIBRATE`: vibración al tocar los controles (se puede apagar).
- Sin anuncios, sin cuentas, sin estadísticas ni rastreo.
- Cada versión publicada lleva su huella **SHA-256** y su análisis de **VirusTotal**. Para comprobar tu descarga:
  - Windows: `certutil -hashfile mua-android-<versión>.apk SHA256`
  - Linux/macOS: `sha256sum mua-android-<versión>.apk`
- Todas las versiones están firmadas con la misma clave. Android no deja que un APK modificado por otra persona
  reemplace al instalado, y solo descarga actualizaciones de este repositorio.

## Hacer tu propia versión

Puedes hacer un *fork* (tu propia rama) y modificarlo. El proceso es avanzado: se compila en Windows con WSL
(Ubuntu 24.04) y necesitas **tu propio `default.xex`**, porque el código del juego se genera a partir de él y no
está en este repositorio.

- `herramientas/setup-wsl.sh`: instala el compilador, CMake, el SDK y el NDK de Android.
- `sdk/`: ReXGlue con los cambios de MUA (`rexglue-mua.bundle`) y los parches para Android (`parches-android/`).
- `parches-mua/`: los cambios de este port sobre el código de saulob (se aplican con `git am`).
- `android/`: la app (Java), el CMake nativo y `build_apk.sh`, que compila y firma el APK.
- `herramientas/publicar.sh`: sube el código y publica el APK como nueva versión.

Si publicas tu versión, usa **tu propia clave de firma** y cambia `REPO` en
`android/java/com/portaliance/mua/Actualizador.java` por tu repositorio.

## Créditos y licencias

- **saulob**: [Marvel Ultimate Alliance Bundle Recompiled](https://github.com/saulob/marvel-ultimate-alliance-bundle-recompiled),
  el port de PC en el que se basa este proyecto.
- **ReXGlue SDK** (Tom Clay y colaboradores, con partes del proyecto Xenia): `licencias/ReXGlue-LICENSE.txt`.
- Bibliotecas incluidas en el APK (FFmpeg, SDL, fmt, spdlog y otras): `licencias/THIRD-PARTY-LICENSES.txt`.
- El código propio de este port (app Android, controles, instalador, actualizador, scripts y optimizaciones) se
  publica con la licencia **MIT** (`LICENSE`). El código de terceros conserva su propia licencia.
- *Marvel: Ultimate Alliance* y sus archivos pertenecen a sus titulares de derechos.

---

## English summary

Unofficial Android port of *Marvel: Ultimate Alliance* (Xbox 360), natively recompiled for ARM64 with ReXGlue, based
on saulob's PC port. **No game files are included**: you need your own extracted US copy of the game (the app checks
`default.xex`). Install the APK from [Releases](../../releases/latest), pick your game folder, and update later from
Settings › *Buscar actualización*. The app only uses the internet to check this repository's releases and sends no
personal data. Every release lists the APK's SHA-256 and a VirusTotal scan. The project's own code is MIT-licensed;
third-party code keeps its own licenses (see `licencias/`). Not affiliated with Marvel or Activision.

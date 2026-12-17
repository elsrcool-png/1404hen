# PS4 HOST 1404 para Android

Android app que ejecuta el servidor Python original desde los archivos de la rama `main` de este repositorio.

## Qué hace el build de GitHub Actions

1. Descarga la rama `main` de `elsrcool-png/1404hen`.
2. Copia el repositorio HEN completo a los assets privados de la aplicación, conservando sus rutas.
3. Integra `serve_1404.py` como módulo Python de Chaquopy.
4. Compila una APK debug para `arm64-v8a`.
5. Publica `app-debug.apk` como artefacto de GitHub Actions.

No descarga el exploit durante el uso de la aplicación. Los archivos se empaquetan dentro de la APK.

## Compilación local

Requisitos: JDK 17, Android SDK 35 y NDK 27.2.12479018.

Desde esta carpeta, ejecuta:

```bash
gradle --no-daemon assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

## Uso

1. Instala la APK.
2. Conecta el teléfono y la PS4 a la misma red Wi-Fi.
3. Abre PS4 HOST 1404 y pulsa INICIAR HOST.
4. Abre en el navegador de PS4 la URL mostrada por la aplicación.
5. Pulsa DETENER HOST cuando termines.

La aplicación requiere una prueba en el teléfono real para confirmar el comportamiento de red y del servicio en segundo plano.

# PS4 Host 1404 for Android

## Compatibilidad
- Android 7.0 (API 24) o superior.
- ARM64 (arm64-v8a) y ARM de 32 bits (armeabi-v7a), cubriendo la gran mayoría de teléfonos y tablets Android.
- No se puede garantizar compatibilidad universal con dispositivos x86 poco comunes, ROM modificadas o fabricantes con restricciones agresivas de procesos.

## Mantener el servidor activo al minimizar
1. Pulsa INICIAR HOST.
2. Comprueba que aparece la notificación persistente PS4 Host 1404.
3. Puedes pulsar Inicio, cambiar de aplicación, bloquear la pantalla o quitar la app de Recientes. El servidor funciona en un servicio Android independiente de la pantalla.
4. Mantén Wi-Fi activo y no elimines la notificación. El servicio mantiene un bloqueo parcial de CPU y un bloqueo Wi-Fi mientras está activo.
5. En Xiaomi/Redmi/POCO, Huawei, OPPO, Vivo y algunos Samsung, abre PERMITIR ACTIVIDAD EN SEGUNDO PLANO y configura batería sin restricciones o permite actividad en segundo plano.
6. Para detener el host, usa DETENER HOST o la acción DETENER de la notificación.

Android puede detener la app por Forzar detención, reinicio del teléfono, restricciones del usuario o gestores de batería del fabricante. Tras reiniciar el teléfono o forzar detención, abre la app e inicia el host de nuevo.

## Build
JDK 17 y Android SDK 36. GitHub Actions compila app/build/outputs/apk/debug/app-debug.apk.

## Implementación
Servidor Python original en servicio foreground; bloqueo CPU y Wi-Fi; notificación persistente con acción detener; ciclo de vida separado de la interfaz; recursos incluidos en APK, sin descargas durante ejecución.

No expongas este host a redes no confiables. El servidor original incluye un endpoint de comandos remotos.

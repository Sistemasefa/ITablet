# Punto de control ITablet — 2 de diciembre de 2026

## Estado del repositorio

- Rama de trabajo: `codex/itablet`.
- Último cambio: `69cd649`.
- La rama está publicada en GitHub.
- La rama `feature/android-direct-sap` es anterior y no debe usarse para compilar esta versión.

## API local

La API `server/ITabletLotApi` está publicada y validada en el servidor Windows/SAP.

- URL local: `https://localhost:5080`.
- La API consulta SQL Server `SVERP` con autenticación integrada.
- La conexión SQL usa el certificado interno del servidor (`TrustServerCertificate=True`).
- La cuenta interactiva `EFAALIMENTOS\Administrador` tiene `db_datareader` en `AlimentosEFA`.
- `/health` responde `{"status":"ok"}`.
- `/api/bases` devuelve `AlimentosEFA`.
- `/api/almacenes?baseDatos=AlimentosEFA` devuelve almacenes activos `ALM%`.
- `/api/lotes?baseDatos=AlimentosEFA&almacen=ALMPTTUL` devuelve artículos, existencias y lotes.
- Se corrigieron nombres de almacén nulos.
- Se contemplan artículos gestionados por lote y artículos sin lote.

La API requiere la cabecera `X-ITablet-Api-Key`. La clave está solamente en el `appsettings.json` local del servidor y no debe subirse a GitHub.

## Android

- La aplicación tiene cliente `ITabletApiClient`.
- La configuración API se guarda cifrada en el dispositivo.
- La pantalla de configuración incluye URL y clave API.
- La carga de almacenes y existencias usa la API cuando está configurada y conserva Service Layer como respaldo.
- La versión visible de la aplicación es `0.2`.
- La pantalla de configuración ahora permite desplazamiento vertical.
- Se agregó el botón `Configurar conexiones` desde la pantalla principal.

## Compilación

Android Studio debe abrir la copia correcta:

```text
C:\Users\Solsnake\StudioProjects\ITablet
```

La rama debe ser `codex/itablet`. Después de `Git > Pull` y sincronización Gradle, compilar con:

```text
Build > Build Bundle(s) / APK(s) > Build APK(s)
```

El APK debug se genera en `android/app/build/outputs/apk/debug/app-debug.apk`.

## Próximo paso

Instalar el APK de la versión 0.2, abrir `Configurar conexiones`, introducir la URL de la API y la clave local, guardar la configuración y crear un inventario nuevo. Confirmar que los artículos gestionados por lote aparecen separados por número de lote.

## Seguridad pendiente

Antes de producción se debe instalar un certificado HTTPS confiable para la API y restringir el puerto 5080 mediante firewall al segmento de tablets. No compartir la clave API en chats, capturas ni repositorio.

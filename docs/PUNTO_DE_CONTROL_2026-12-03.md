# Punto de control ITablet — 3 de diciembre de 2026

## Repositorio

- Rama: `codex/itablet`.
- Último commit: `39e68e7` (`Mostrar numero de lote en inventario`).
- Los cambios están publicados en GitHub.
- Android Studio debe trabajar sobre la rama `codex/itablet`, no sobre `feature/android-direct-sap`.

## API validada

- Servidor: `SVERP`, SQL Server y sociedad `AlimentosEFA`.
- API: `https://192.168.1.99:5080`.
- `/api/bases` responde `AlimentosEFA`.
- `/api/almacenes` responde almacenes activos con código `ALM%`.
- `/api/lotes` responde HTTP 200 y datos de lotes; se verificaron respuestas de 208 registros.
- La API filtra artículos `PT%`, activos y con existencia distinta de cero.
- Soporta artículos gestionados por lote y sin lote.
- La clave se envía mediante `X-ITablet-Api-Key` y no está en GitHub.

## Android

- La aplicación tiene `ITabletApiClient`.
- URL y clave API se almacenan cifradas en el dispositivo.
- La API se usa para almacenes y existencias cuando está configurada; Service Layer queda como respaldo.
- La compilación debug usa fijación del certificado SHA-256 proporcionado para `192.168.1.99:5080`.
- La excepción de hostname solo funciona en debug y está restringida a esa IP y certificado.
- La pantalla de configuración tiene desplazamiento vertical.
- Se agregó `Configurar conexiones` desde la pantalla inicial.
- La interfaz ahora muestra `Lote: <número>` cuando existe; el texto anterior fijo `Sin desglose por lote` fue corregido.

## Evidencia de la última prueba

La API registró solicitudes exitosas:

```text
GET /api/almacenes?baseDatos=AlimentosEFA -> 200
GET /api/lotes?baseDatos=AlimentosEFA&almacen=ALMPTPUE -> 200
```

La API estaba entregando los lotes; el problema restante era exclusivamente la etiqueta fija de la interfaz Android.

## Próximo paso

1. En Android Studio hacer `Git > Pull` sobre `codex/itablet`.
2. Sincronizar Gradle y compilar el APK debug.
3. Instalar el APK nuevo.
4. Crear un inventario nuevo y verificar que cada fila muestre `Lote: ...`.

## Pendientes de producción

- Sustituir el certificado local por uno confiable cuyo nombre incluya la IP o un nombre DNS válido.
- Retirar la excepción de certificado fijado de debug antes de una compilación de producción.
- Mantener la clave API fuera del repositorio y limitar el puerto 5080 mediante firewall.

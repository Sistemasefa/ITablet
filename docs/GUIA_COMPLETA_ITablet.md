# ITablet — guía completa de instalación, operación y mantenimiento

Fecha: 3 de diciembre de 2026  
Rama de referencia: `codex/itablet`

## 1. Qué es ITablet

ITablet es una aplicación Android para realizar inventarios de SAP Business One 10. La aplicación consulta las existencias mediante una API local de solo lectura instalada en el mismo Windows Server donde está SQL Server. La tablet no se conecta directamente a SQL Server.

El flujo general es:

1. La API consulta las bases SAP activas, almacenes activos y existencias por lote.
2. La tablet descarga el inventario del almacén seleccionado y lo guarda localmente.
3. El usuario captura kilos y piezas, incluso en varias ubicaciones para el mismo lote.
4. La aplicación consolida los totales y conserva el historial de cada suma.
5. El inventario puede consultarse posteriormente y exportarse a Excel/enviarse por correo.

## 2. Componentes y ubicaciones

| Componente | Ubicación | Función |
|---|---|---|
| API | `server/ITabletLotApi` | Consulta SQL protegida para la tablet |
| Aplicación Android | `android` | Configuración, descarga y captura del inventario |
| API publicada | `C:\ITablet\LotApi` | Archivos ejecutables del servidor Windows |
| SQL Server | Servidor `SVERP` | Bases SAP y tablas de inventario |
| Documentación | `docs` | Guías y puntos de recuperación |

## 3. Requisitos

### Servidor Windows

- Windows Server con SQL Server accesible localmente.
- .NET 8 Hosting Runtime o SDK 8 instalado.
- Permiso de lectura sobre las bases SAP desde la identidad que ejecuta la API.
- Puerto TCP 5080 disponible para la red de tablets.
- Certificado HTTPS configurado para la API.

### Equipo Android/Android Studio

- Android Studio y SDK Android instalados.
- JDK compatible con el proyecto.
- Acceso a Git y al repositorio.
- Tablet en la misma red que el servidor.

## 4. Configuración de la API en Windows Server

Desde PowerShell:

```powershell
cd C:\ITablet\server\ITabletLotApi
Copy-Item appsettings.json.example appsettings.json
notepad appsettings.json
```

El archivo debe contener una clave larga y aleatoria. No se debe subir `appsettings.json` al repositorio:

```json
{
  "SqlServer": "SVERP",
  "ApiKey": "REEMPLAZAR_POR_UNA_CLAVE_LARGA_Y_PRIVADA",
  "Urls": "https://0.0.0.0:5080"
}
```

Generar una clave desde PowerShell:

```powershell
[Convert]::ToBase64String((1..32 | ForEach-Object { [byte](Get-Random -Maximum 256) }))
```

La identidad de Windows que ejecute la API necesita permisos de conexión y lectura en SQL Server. Si se usa una cuenta de servicio, otorgar permisos a esa cuenta; no compartir la clave de API con la contraseña de SAP.

## 5. Publicar y ejecutar la API

```powershell
cd C:\ITablet
git pull origin codex/itablet
cd C:\ITablet\server\ITabletLotApi
dotnet restore
dotnet publish -c Release -r win-x64 --self-contained false -o C:\ITablet\LotApi
Test-Path C:\ITablet\LotApi\appsettings.json
cd C:\ITablet\LotApi
.\ITabletLotApi.exe
```

La consola debe mostrar:

```text
Now listening on: https://0.0.0.0:5080
Application started
```

Para detenerla, presionar `Ctrl+C`. Para producción conviene registrarla como servicio de Windows usando una cuenta de servicio dedicada.

## 6. Pruebas de la API

En otra ventana de PowerShell:

```powershell
$config = Get-Content C:\ITablet\LotApi\appsettings.json | ConvertFrom-Json
$headers = @{ "X-ITablet-Api-Key" = $config.ApiKey }

Invoke-RestMethod https://localhost:5080/health
Invoke-RestMethod -Headers $headers https://localhost:5080/api/bases
Invoke-RestMethod -Headers $headers "https://localhost:5080/api/almacenes?baseDatos=AlimentosEFA"
Invoke-RestMethod -Headers $headers "https://localhost:5080/api/lotes?baseDatos=AlimentosEFA&almacen=ALMPTTUL"
```

No escribir `GET` dentro de la URL. La URL correcta empieza directamente por `https://`.

Los endpoints protegidos son:

- `GET /api/bases`: bases SAP en estado `ONLINE` que contienen las tablas esperadas.
- `GET /api/almacenes?baseDatos=...`: almacenes activos cuya clave comienza con `ALM`.
- `GET /api/lotes?baseDatos=...&almacen=...`: artículos con existencia distinta de cero, incluyendo artículos gestionados por lote y artículos no gestionados por lote.

## 7. Configuración inicial de Android

1. Abrir la aplicación.
2. Iniciar sesión de Microsoft 365 si se requiere correo.
3. Capturar el usuario y contraseña de SAP.
4. Escribir la base SAP, por ejemplo `AlimentosEFA`.
5. Escribir la URL de la API, por ejemplo `https://192.168.1.99:5080`.
6. Escribir la clave de API exactamente igual a `ApiKey` del servidor.
7. Guardar la configuración de API.
8. Conectar SAP y consultar almacenes.

La clave se guarda protegida en el dispositivo y el campo se limpia después de guardar. Si la API usa un certificado cuyo nombre no coincide con la IP, la aplicación utiliza el pin configurado para pruebas; no desactivar la validación en producción.

## 8. Crear un inventario

1. Escribir el responsable.
2. Tomar la fotografía obligatoria.
3. Seleccionar un almacén.
4. Pulsar **Iniciar y descargar inventario actual**.
5. Esperar a que termine la descarga.

Los artículos se muestran consolidados por clave. Si un artículo tiene varios lotes, la pantalla principal muestra la suma SAP del artículo. Al seleccionar el artículo se abre el detalle de sus lotes.

## 9. Reconteo, sumas e historial

### Primer reconteo

- Capturar kilos y piezas.
- Guardar el conteo.
- El lote queda bloqueado para evitar modificar accidentalmente el primer registro.

### Suma adicional

- Abrir nuevamente el lote.
- Pulsar `+`.
- Capturar los kilos y piezas encontrados en otra ubicación.
- Guardar.

El total del lote se actualiza sumando todas las capturas. El historial aparece en una columna desplazable, una línea por captura:

```text
10 kg - 10 PZ
25 kg - 25 PZ
```

Cada línea tiene un botón rojo `X` a la derecha. Al pulsarlo se solicita confirmación. Si se confirma, se elimina esa captura y se recalculan los totales. Si se eliminan todas las capturas, el lote vuelve a quedar pendiente.

### Lote encontrado físicamente pero ausente en SAP

Desde el detalle del artículo usar **Agregar lote encontrado**, escribir el número de lote, kilos y piezas y guardar. Este lote queda marcado como manual y se muestra en amarillo.

## 10. Colores de resultado

La comparación se realiza sobre kilos contados frente a kilos SAP:

| Resultado | Color |
|---|---|
| Entre 99% y 101% | Verde claro |
| Menos de 99% | Rojo claro |
| Más de 101% | Azul claro |
| Lote manual con SAP igual a cero | Amarillo |

En la vista consolidada se compara el total del artículo. En el detalle se compara cada lote individualmente.

## 11. Excel y correo

El Excel contiene únicamente el detalle por lote. Cada fila incluye artículo, lote, descripción, almacén, cantidad SAP, cantidad contada, piezas, diferencia y estado. Los colores de cada fila conservan el resultado del lote. Los lotes manuales también aparecen.

La integración de Microsoft 365 se usa para enviar el resultado por correo. Si el correo falla, el inventario local permanece guardado y puede consultarse desde **Consulta de inventarios anteriores**.

## 12. Compilar la aplicación Android

En Android Studio:

1. Cambiar a la rama `codex/itablet`.
2. Ejecutar **Git Pull**.
3. Pulsar **Sync Project with Gradle Files**.
4. Ejecutar `assembleDebug` desde el panel Gradle o desde una terminal donde exista el wrapper:

```powershell
cd C:\Users\Solsnake\StudioProjects\ITablet\android
.\gradlew.bat assembleDebug
```

El APK de depuración suele quedar en `android\app\build\outputs\apk\debug\app-debug.apk`.

## 13. Problemas frecuentes

### `401 API key inválida`

La clave enviada no coincide con `appsettings.json`. Volver a cargar la clave desde el archivo y configurarla en la aplicación. No confundir la clave de API con la contraseña de SAP.

### `500 Internal Server Error` al consultar bases

Revisar la consola de la API. Errores de certificado SQL se corrigen con `TrustServerCertificate=True` en la conexión. Errores de inicio de sesión indican que la cuenta que ejecuta la API no tiene acceso a SQL Server.

### `Login failed for user`

Conceder acceso en SQL Server a la identidad real del proceso. Comprobar servicios de Windows y no asumir que siempre es `NETWORK SERVICE`.

### `Hostname ... not verified` o certificado no confiable

El certificado debe incluir el nombre/IP usados por la tablet. Para pruebas, verificar que la huella configurada sea la del servidor correcto. En producción instalar un certificado válido y no aceptar certificados vencidos.

### No aparecen almacenes

Verificar que la base esté en línea, que las claves comiencen por `ALM`, que el almacén esté activo y que la API tenga permisos de lectura.

### La pantalla no se desplaza

Usar la versión actual de la rama: la configuración, los almacenes, los artículos y el historial usan contenedores desplazables. Si aparece una versión anterior, hacer `Git Pull`, sincronizar Gradle y reinstalar el APK.

## 14. Recuperación y puntos de control

Punto actual: `docs/PUNTO_DE_CONTROL_2026-12-03-reconteos.md`.  
Commit de documentación más reciente: `b14f631`.

Para recuperar el código:

```powershell
cd C:\ITablet
git fetch origin codex/itablet
git switch codex/itablet
git pull origin codex/itablet
```

No borrar los datos de la aplicación durante una actualización sin respaldo o autorización: la base local contiene inventarios pendientes e historial de reconteos.

## 15. Seguridad operativa

- No publicar `appsettings.json`, contraseñas, claves API, certificados privados ni tokens.
- Mantener el puerto 5080 limitado a la red de tablets mediante firewall.
- Mantener SQL Server cerrado a las tablets; solo la API debe acceder a SQL.
- Usar una cuenta de servicio con privilegios mínimos.
- Rotar la clave API si se comparte o se sospecha que fue expuesta.
- No usar la aceptación de certificados vencidos fuera de pruebas controladas.

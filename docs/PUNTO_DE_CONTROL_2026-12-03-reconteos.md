# Punto de control — 3 de diciembre de 2026

## Estado del repositorio

- Rama: `codex/itablet`
- Último commit funcional: `b3deb22` — historial de reconteos por lote.
- La API local y la aplicación Android forman parte del proyecto.

## Funcionalidad implementada

- Inventario agrupado por artículo y detalle individual por lote.
- Exportación de Excel únicamente con el detalle por lote.
- Colores del Excel y de la aplicación según el resultado del conteo:
  - Verde: entre 99% y 101% de SAP.
  - Rojo: menos de 99%.
  - Azul: más de 101%.
  - Amarillo: lote agregado manualmente.
- Primer reconteo de un lote guardado y bloqueado.
- Botón `+` para sumar kilos y piezas encontrados posteriormente.
- Historial por lote, con una línea por cada suma en formato `10 kg - 10 PZ`.
- Historial mostrado en una columna desplazable.
- Botón rojo `X` a la derecha de cada línea.
- Confirmación antes de eliminar un conteo.
- Al eliminar, se recalculan los totales acumulados; si se eliminan todos, el lote vuelve a quedar pendiente.
- La base local de Android se actualiza a versión 2 y crea la tabla `recount_history`.

## Próximo paso para continuar

En Android Studio:

1. Ejecutar `Git Pull` en la rama `codex/itablet`.
2. Sincronizar Gradle.
3. Compilar e instalar el APK.
4. Probar un lote con un primer conteo, una suma adicional y la eliminación de una línea del historial.

Este documento es un punto de recuperación; no borrar la base local de la tablet antes de probar la migración de la versión 1 a la 2.

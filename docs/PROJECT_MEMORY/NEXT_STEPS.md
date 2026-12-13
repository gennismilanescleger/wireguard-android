# WG Turbo — Próximos pasos

Fecha: 2026-12-13. Orden pensado para no compilar ni publicar nada sin
la aprobación que corresponda. Especificación en `MASTER.md`, estado en
`CURRENT_STATE.md`.

## 1. Cerrar el lote 1 (cerrado en local el 2026-12-13)

- [x] Identidad: `wireguardPackageName=com.gennis.wgturbo`, etiqueta
      «WG Turbo», `wireguardVersionName=1.0.20260315-turbo1`,
      `wireguardVersionCode=520` (en `gradle.properties` y donde la
      etiqueta viva). Hecho en `edc923ba`: applicationId y rutas nativas
      usan el paquete nuevo; el namespace se mantiene
      `com.wireguard.android` a propósito (paquetes de código/R).
- [x] Actualizador oficial desactivado: sin comprobación de
      actualizaciones, sin descarga de `download.wireguard.com` y sin
      `REQUEST_INSTALL_PACKAGES` si solo lo usaba el updater.
- [x] `abiFilters += "arm64-v8a"` en `ui` (y por higiene en `tunnel`).
- [x] Fijar en Gradle `ndkVersion = "27.2.12479018"` (debe coincidir con
      el workflow) y la versión de CMake que instale el workflow
      (`3.31.6`), o ajustar ambos sitios a la vez. (Hecho en el lote 1:
      NDK y CMake fijados en Gradle y workflow.)
- [x] Función 1 completa según `MASTER.md` §8: actividad de importación
      exportada (`ACTION_VIEW`/`ACTION_SEND`, `text/plain` +
      `application/octet-stream`, esquemas `content`/`file`), lectura
      inmediata del URI, límite de tamaño, validación `Config.parse`,
      confirmación con nombre editable/endpoint/AllowedIPs/DNS sin
      mostrar claves, duplicados sin sustitución silenciosa, nunca
      auto-activar, importación original (selector/QR/zip) intacta.
      Hecho en `0c9708af`, sin probar en teléfono.
- [x] Firma interina: `release` firmado con llave debug en Gradle y
      workflow en `assembleRelease` (registrado en `MASTER.md` §11).
      Queda pendiente la llave estable (sección 3).
- [x] Verificación local solo como prueba: `assembleRelease` OK, APK
      6.487.644 bytes solo arm64-v8a, paquete/versión/etiqueta/
      targetSdk 36/intent-filters comprobados con aapt2, tests tunnel
      10/10 por JUnitCore. Evidencia en `CURRENT_STATE.md`. No es
      entrega.
- [x] Actualizar `CURRENT_STATE.md` con lo realmente hecho y su
      evidencia; nada «verificado en teléfono» sin teléfono.

## 2. Publicar cuando Saw inicie sesión en GitHub

Bloqueo actual: el fork espera el inicio de sesión de Saw (ver
`CURRENT_STATE.md`). Cuando lo haga, con su autorización para publicar:

- [ ] Crear el fork en su cuenta (destino previsto:
      `gennismilanescleger/wireguard-android`, a confirmar en el
      momento) y comprobar que los submódulos resuelven desde el fork.
- [ ] Push de la rama `personalizado` (con la memoria incluida).
- [ ] Activar GitHub Actions en el fork si viene desactivado y lanzar
      el workflow `build-apk.yml` (push o `workflow_dispatch`).
- [ ] Verificar el artefacto en el registro de la ejecución: APK
      subido, tamaño, SHA-256, solo `lib/arm64-v8a/`, y
      paquete/versión/etiqueta según `aapt2 dump badging`.
- [ ] Si la compilación falla, corregir con evidencia del registro
      (NDK/CMake/Go descargado son los sospechosos habituales) y
      actualizar la memoria con la causa real.
- [ ] Entregar a Saw el enlace al artefacto con cambios, limitaciones,
      tamaño, arquitectura, commit e instrucciones de instalación.

## 3. Firma estable (decisión de Saw, antes de entregar versiones seguidas)

- [ ] Explicar a Saw: la llave debug de CI es efímera y cada artefacto
      puede no instalar encima del anterior; instalar encima exige una
      llave estable guardada como secreto de Actions, que es la
      identidad de la app (si se pierde, desinstalar).
- [ ] Si aprueba: generar keystore, guardarlo solo como secreto de
      Actions (nunca en el repo), firmar `release`, pasar el workflow a
      `assembleRelease` y documentarlo. Si no: asumir desinstalación
      entre artefactos y decirlo en cada entrega.

## 4. Pruebas del lote 1 en el Samsung Galaxy S20 FE 5G

- [ ] Instalar el artefacto de Actions junto a la WireGuard oficial
      (convivencia por paquete propio).
- [ ] Abrir `.conf` desde Archivos, Telegram y WhatsApp; compartir un
      `.conf` hacia WG Turbo; confirmar que pide confirmación, no
      muestra claves y no auto-activa.
- [ ] Texto normal (`.txt`) y config inválida: rechazados sin crear
      nada. Duplicado de nombre: renombrar/cancelar sin perder el
      existente. Cancelar la confirmación no crea túnel.
- [ ] Importación original intacta: selector de archivos, QR, zip.
- [ ] Túnel importado conecta de verdad (tráfico por la IP del túnel) y
      el actualizador oficial no aparece ni ofrece actualizar.
- [ ] Registrar resultados en `CURRENT_STATE.md` con fecha; los fallos
      se corrigen en un lote nuevo, no en silencio.

## 5. Lote 2 — Turbo automático y latencia

Solo tras cerrar y probar el lote 1, y con el diseño de `MASTER.md`
§9–§10:

- [ ] **Spike Turbo primero** (§9.4): demostrar que el filtro puede
      interponerse entre el TUN y wireguard-go sin sustituir el motor
      (fd virtual tipo socketpair; si no, adaptador fino de pegamento
      con aprobación expresa de Saw). Sin spike verde no se construye
      el resto ni se promete aislamiento.
- [ ] Atribución de flujo por UID (`getConnectionOwnerUid`) probada con
      el tráfico UDP real de CODM; tabla de flujos, retorno, flujos sin
      atribuir descartados.
- [ ] Servicio monitor (UsageStats + primer plano), máquina de estados
      armado → aislando → gracia → restauración del estado anterior,
      pantalla Turbo y permisos de una sola vez.
- [ ] Pruebas de fuga y límites (§9.6–§9.7): otra app sin red con el
      juego conectado por WireGuard, salida del juego restaura sola,
      muerte del proceso documentada sin maquillar, Private DNS,
      redes fijadas por app, IPv6, DNS de la config, batería/latencia
      en partida real.
- [ ] Preguntar a Saw lo pendiente: rearmar tras reinicio, apps
      acompañantes si CODM las necesita, periodo de gracia.
- [ ] **Latencia** (§10): sonda handshake Noise IK (con PSK si la hay,
      cookie tratada, anti-replay y roaming gestionados), estados de
      UI, caché TTL, nunca sondear el túnel activo, etiqueta
      «Respuesta WG ≈ X ms». Probar contra un servidor real de Saw y
      contra un endpoint caído (debe decir «sin respuesta», no inventar
      un diagnóstico).
- [ ] Actualizar memoria y entregar por Actions con limitaciones
      honestas, igual que el lote 1.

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

## 2. Publicar (hecho el 2026-12-13)

- [x] Fork creado: `gennismilanescleger/wireguard-android`.
- [x] Push de la rama `personalizado` con el lote 1 (`4151c311`);
      workflow creado por la web (`f30be87`).
- [x] Ejecución #1 de Actions con éxito (5m 51s):
      https://github.com/gennismilanescleger/wireguard-android/actions/runs/49114904977
- [x] Artefacto `wg-turbo-apk` verificado en el resumen del job:
      6.487.644 bytes, SHA-256
      `291fb706ccb897d5de7036e429880865dd38f32244e99b0711b127439b051a1e`,
      solo arm64-v8a, firma debug efímera. El resumen no mostró
      paquete/versión según aapt2.
- [x] Entregado a Saw el enlace al artefacto con cambios, limitaciones,
      tamaño, SHA-256, commit e instrucciones de instalación/prueba.
      Pendiente su veredicto en el teléfono (sección 4).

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

## Tras turbo2 (2026-12-13)

- [ ] Veredicto de Saw en el teléfono de todo turbo2 (ver
      CURRENT_STATE §Lote turbo2): importación/modal/nombres,
      diagnóstico, latencia, Turbo con CODM y restauración.
- [ ] Si Turbo bloquea también al juego (DNS sin atribuir u otro
      flujo), recoger diagnóstico y ajustar sin abrir fugas a ciegas.
- [x] Firma estable aprobada por Saw el 2026-12-13: keystore generado
      (certificado SHA-256 `F1:2E:A9:22:D1:07:BD:A4:81:A7:1D:AB:C3:90:FB:13:65:C9:6A:07:64:7E:C8:5F:9B:42:79:4A:E7:F6:D7:7A`), respaldo cifrado para
      Saw, Gradle/workflow firmando solo desde secretos y fallando si
      faltan. Los 4 secretos quedaron creados y verificados en GitHub
      Actions el 2026-12-14 (sin valores en repo/chat/Telegram) y el
      cambio subido a `personalizado`. Pendiente: revocar el token
      temporal usado y compilar con la llave solo en el próximo lote
      aprobado.
- [ ] Actualizador interno: sigue pendiente; no se improvisó.

## Lote turbo3 preparado en local (2026-12-14)

- [x] Aligerado seguro + retirada QR/root/huella/TV implementados en
      local como turbo3 build 522 (detalle en CURRENT_STATE).
- [ ] Actualizar el workflow remoto por la web para inyectar los
      secretos de firma estable; sin eso no compilar en Actions.
- [ ] Subir turbo3 y compilar una sola vez en Actions; verificar
      tamaño real (esperado ~3,3–3,5 MB de descarga según auditoría),
      solo `libwg-go.so` + datastore en `lib/arm64-v8a/`, firma con el
      certificado estable y que no quedan entradas QR/kernel/huella/TV.
- [ ] Entregar por Telegram + chat con historial; avisar última
      desinstalación (firma estable nueva frente a turbo2).
- [ ] Veredicto de Saw en el S20 FE de turbo2 y turbo3.

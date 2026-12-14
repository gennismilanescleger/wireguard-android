# WG Turbo — Estado actual

Fecha: **2026-12-13**. Este archivo refleja el presente; la
especificación estable está en `MASTER.md` y los pasos siguientes en
`NEXT_STEPS.md`. Nada de lo aquí descrito como implementado está
verificado en el teléfono salvo que se diga expresamente con su
evidencia.

## Base

- Copia local del espejo oficial `WireGuard/wireguard-android`,
  rama local de trabajo **`personalizado`** sobre `master` @
  `e7b3a3c118836e112620b1302a8ba1873ad4daac` (2026-03-17), versión
  upstream 1.0.20260315 (versionCode 519), paquete upstream
  `com.wireguard.android`.
- Submódulos: `wireguard-tools` @
  `e2ecaaa739144997ccff89d6ad6ec81698ea6ced`, `elf-cleaner` @
  `7efc05090675ec6161b7def862728086a26c3b1f`.
- Auditoría Fase 1 (solo lectura) terminada el 2026-12-13; sus
  conclusiones están incorporadas en `MASTER.md`.
- **Fork creado y lote 1 publicado** (2026-12-13):
  `gennismilanescleger/wireguard-android`, rama `personalizado` con el
  lote 1 (commit `4151c311`) y workflow creado por la web (commit
  `f30be87`). Ejecución #1 de Actions terminada con éxito y artefacto
  entregado a Saw para probar; nada verificado en el teléfono.

## Estado por función / pieza

| Pieza | Estado | Detalle |
|---|---|---|
| Memoria del proyecto (`docs/PROJECT_MEMORY/`) | Implementado | MASTER, CURRENT_STATE y NEXT_STEPS creados el 2026-12-13; en GitHub en `4151c311`, actualizados tras la ejecución #1 |
| Workflow de Actions (`.github/workflows/build-apk.yml`) | Implementado y verificado en CI | Creado por la web en `f30be87`; ejecución #1 con éxito el 2026-12-13 (ver abajo). Compila `assembleRelease` firmado con llave debug temporal: ver firma abajo |
| Identidad: paquete `com.gennis.wgturbo`, etiqueta «WG Turbo», versión `1.0.20260315-turbo1` (520) | Implementado; verificado en APK local, no en teléfono | Commit local `edc923ba`. Namespace se mantiene `com.wireguard.android` (R/BuildConfig); solo cambia applicationId |
| Actualizador oficial desactivado | Implementado, sin verificar en teléfono | Commit `edc923ba`: sin `monitorForUpdates`, sin `REQUEST_INSTALL_PACKAGES` ni receiver. El código de Updater queda inerte (Snackbar en estado Complete) |
| Función 4: arm64-v8a exclusivo (`abiFilters`) | Implementado y verificado en APK local | Commit `edc923ba`: abiFilters en ui y tunnel, NDK 27.2.12479018 y CMake 3.31.6 fijados. APK local de prueba contiene solo `lib/arm64-v8a/` (ver verificación abajo) |
| Función 1: abrir/compartir `.conf` directo | Implementado, sin verificar en teléfono | Commits locales `0c9708af` + `70847ef8` (corrección de compilación): VIEW/SEND/SEND_MULTIPLE, `text/plain` + `application/octet-stream` + zip, `Config.parse`, límites de tamaño, confirmación sin claves, duplicados con sustitución opcional. Nada probado en el S20 FE |
| Función 2: Modo Turbo automático | Aprobado, pendiente | Diseño detallado en `MASTER.md` §9. Sin código. El punto crítico (interponer el filtro sin sustituir wireguard-go) exige spike antes de construir |
| Función 3: latencia «Respuesta WG ≈ X ms» | Aprobado, pendiente | Diseño en `MASTER.md` §10. Sin código, sin sonda probada contra ningún servidor |
| Firma | Llave estable aprobada por Saw el 2026-12-13, secretos creados y verificados en Actions el 2026-12-14 | Keystore generado (RSA 4096, alias `wg-turbo`, certificado SHA-256 `F1:2E:A9:22:D1:07:BD:A4:81:A7:1D:AB:C3:90:FB:13:65:C9:6A:07:64:7E:C8:5F:9B:42:79:4A:E7:F6:D7:7A`), respaldo cifrado preparado para Saw y Gradle/workflow cambiados para firmar release solo desde secretos de Actions fallando si faltan. Los 4 secretos ya están creados y verificados en GitHub Actions el 2026-12-14 (sin valores en repo/chat/Telegram); turbo2 sigue con firma debug temporal y la primera versión con llave estable exigirá una última desinstalación |
| Publicación (fork + push + Actions) | Hecho | Fork `gennismilanescleger/wireguard-android`, rama `personalizado`, ejecución #1 con éxito y artefacto `wg-turbo-apk` |
| Pruebas en el Samsung Galaxy S20 FE 5G | Pendiente | Ninguna. Ni instalación, ni importación `.conf`, ni Turbo, ni latencia están verificados en el dispositivo |

## Lote 1 publicado y compilado en Actions (2026-12-13)

Alcance cumplido en commits locales sobre `e7b3a3c`: `edc923ba`
(fundación), `0c9708af` (función 1), `ee88d051` (memoria + workflow) y
`70847ef8` (corrección de compilación en ImportActivity), subidos al
fork en `4151c311` con el workflow creado por la web en `f30be87`
(la integración no tenía permiso para el workflow).

### Ejecución #1 de Actions — éxito (2026-12-13)

- Run: https://github.com/gennismilanescleger/wireguard-android/actions/runs/49114904977
  (**Success**, duración total 5m 51s; job `assembleRelease (arm64-v8a)`
  5m 48s), sobre el commit `f30be87`.
- Artefacto `wg-turbo-apk` (3.12 MB, digest
  `sha256:86479437b2f0b86ca877398fc79aceb7e4c520a587fab8003a0ed7c698b550c5`):
  https://github.com/gennismilanescleger/wireguard-android/actions/runs/49114904977/artifacts/16676527710
- Resumen del job: `ui-release.apk` de **6.487.644 bytes**, SHA-256
  `291fb706ccb897d5de7036e429880865dd38f32244e99b0711b127439b051a1e`,
  ABI solo arm64-v8a verificado, firma debug efímera de CI. El resumen
  no mostró paquete/versión según aapt2 (paquete `com.gennis.wgturbo`,
  versión `1.0.20260315-turbo1` (520) según el código y el APK local).
- Entregado a Saw con enlace, tamaño, SHA-256, advertencia de firma e
  instrucciones de prueba. **Nada verificado en el teléfono**: falta su
  veredicto (instalación, convivencia con la oficial, abrir/compartir
  `.conf`, inválido/duplicado, conectar un túnel).

### Verificación local (solo prueba, no entrega) — 2026-12-13

- La VM no permite a Java salir a la red (proxy/sandbox), así que las
  dependencias Maven se prefetchearon con `curl` a un repositorio local
  y Gradle compiló contra él; en Actions no hará falta ese rodeo.
- `:ui:assembleRelease` **BUILD SUCCESSFUL** (Gradle 9.3.1, AGP 9.1.0,
  JDK 17, NDK 27.2.12479018, CMake 3.31.6, Go 1.24.3 del Makefile).
- APK local de prueba `ui-release.apk`: **6.487.644 bytes**, SHA-256
  `a7aa75be2fa75bae3fabac52f671aad2473b23d1a097e49916af6e88dac866dc`.
  No es el artefacto de entrega.
- `aapt2 dump badging`: paquete `com.gennis.wgturbo`, versionCode 520,
  versionName `1.0.20260315-turbo1`, etiqueta «WG Turbo», minSdk 24,
  **targetSdk efectivo 36**, `native-code: 'arm64-v8a'`, sin
  `REQUEST_INSTALL_PACKAGES`.
- Librerías del APK: solo `lib/arm64-v8a/` con `libwg-go.so`,
  `libwg.so`, `libwg-quick.so` y `libdatastore_shared_counter.so`.
- Manifiesto del APK: `ImportActivity` exportada con VIEW
  (DEFAULT+BROWSABLE, esquemas content/file, MIME text/plain,
  application/octet-stream y zip) y SEND/SEND_MULTIPLE (DEFAULT,
  mismos MIME sin esquema).
- Tests existentes del módulo `tunnel` (ConfigTest +
  BadConfigExceptionTest): **10/10 OK** ejecutados con JUnitCore sobre
  las clases compiladas. La tarea Gradle `testDebugUnitTest` no pudo
  correr en esta VM porque su ejecutor de tests muere por los sockets
  del sandbox; no es un fallo de los tests.
- Nada de esto verifica comportamiento en el teléfono: instalación,
  importación desde Telegram/WhatsApp/Archivos y conexión real siguen
  pendientes en el S20 FE (NEXT_STEPS §4).

## Firma del artefacto de CI (interina, lote 1)

- El tipo `release` firma temporalmente con la llave debug
  (signingConfig debug en `ui/build.gradle.kts`), y el workflow compila
  `assembleRelease`: artefacto instalable, minificado y con el paquete
  exacto `com.gennis.wgturbo`.
- La llave debug del runner es efímera: artefactos de ejecuciones
  distintas pueden no instalar encima unos de otros.
- Pendiente de decisión de Saw: llave estable como secreto de Actions
  para instalar encima entre versiones. Hasta entonces ningún artefacto
  se presenta como firma definitiva.

## Bloqueos

1. ~~Fork bloqueado~~ **Resuelto el 2026-12-13**: Saw inició sesión,
   se creó el fork `gennismilanescleger/wireguard-android`, se subió el
   lote 1 (`4151c311`), el workflow se creó por la web (`f30be87`) y la
   ejecución #1 terminó con éxito.
2. **Firma definitiva/llave estable pendiente de decisión** (arriba).
   Sin ella, cada artefacto de CI puede exigir desinstalar antes de
   instalar el siguiente.
3. ~~`targetSdk` efectivo sin verificar~~ **Resuelto el 2026-12-13**:
   el APK local declara `targetSdkVersion 36` (AGP lo fija a
   compileSdk). El lote 2 debe contar con las reglas de Android 14-16
   para servicios en primer plano y permisos.

## Lo que no hay que reabrir

Decisiones aprobadas por Saw el 2026-12-13 (detalle en `MASTER.md` §2):
paquete propio, etiqueta, versión, arm64 exclusivo, sin motor nuevo,
sin servicios externos, updater off, `text/plain` aceptado con
validación/confirmación, Turbo automático con cortafuegos interno
(lockdown manual rechazado), permisos una sola vez, latencia por
handshake sin llamarla ping y sin sondear el túnel activo, entrega por
Actions y trabajo por lotes.

## Lote turbo2 (1.0.20260315-turbo2, build 521) — 2026-12-13

Orden de Saw: TODO en un solo lote y una sola entrega. Implementado,
subido al fork en el commit `64dc79b377174aafb27c9d2dcf80c9b4dac15119`
(rama `personalizado`), compilado en Actions con éxito (run
`49160881209`) y entregado a Saw por Telegram con historial el
2026-12-13. Artefacto verificado al descargar: APK 5.715.424 bytes,
SHA-256 `03d09b251917b7af423ac672526a0bee6a4383450e9ed0d3c6312d8eefe46e57`,
paquete `com.gennis.wgturbo`, versión `1.0.20260315-turbo2` (521),
solo `lib/arm64-v8a/`. **Nada probado en el teléfono todavía** salvo
el fallo de turbo1 que lo motivó.

### Causa raíz del compartir que no importaba (verificada)

El `.conf` se compartió desde 3Force Manager: `ACTION_SEND`,
`text/plain`, `EXTRA_STREAM` con Uri de Descargas/MediaStore y
`FLAG_GRANT_READ_URI_PERMISSION`, **sin ClipData**. Sin ClipData, ese
flag no cubre `EXTRA_STREAM`, así que WG Turbo no tenía permiso
efectivo de lectura y no podía leer el archivo. La corrección del
Manager (1.5.364) se hace en su propio chat; aquí no se toca
`admin-3force`. En WG Turbo además había caminos sin catch que podían
cerrar la pantalla en silencio; ya no: todo fallo se ve en pantalla.

### Implementado en turbo2

1. **Importación nunca muda**: `ImportActivity` captura todo, acepta
   `EXTRA_STREAM`, ClipData y `EXTRA_TEXT`, tipos `text/*` +
   octet-stream/zip, permiso denegado con mensaje claro, error visible
   con botón «Copiar diagnóstico». Confirmación como **modal pequeño
   flotante** sobre la app anterior (tema translúcido tipo diálogo, sin
   pantalla completa ni barra de título): nombre rellenado y editable,
   una línea de servidor, Importar/Cancelar; aviso de duplicado solo si
   aplica. Al importar/cancelar vuelve a la app anterior sin abrir la
   lista de túneles. Validación previa con `Config.parse`, nunca
   autoactiva.
2. **Nombres con caracteres especiales**: saneado automático y
   permisivo en abrir/compartir/selector/zip y en lo que Saw escriba en
   el modal: acentos/ñ transliterados, espacios/paréntesis/emojis a
   `-`, `.conf.txt` aceptado, recorte a 15 (límite interno
   `[A-Za-z0-9_=+.-]`), vacío → `importado`, duplicados con sufijo
   `-2` sin pasar el límite. Si el nombre final cambia, se ve en el
   modal antes de importar. Casos probados en desarrollo:
   «Mi Túnel (Casa) ñandú.conf» → `Mi-Tunel-Casa-n`; nombre larguísimo
   recortado; solo símbolos → `importado`; duplicado → `-2`/`-3`.
3. **Copiar diagnóstico** en Ajustes: versión/build, Android/
   dispositivo, último intento de importación (acción, tipo,
   esquema/autoridad sin contenido ni claves, etapa, clase de error) y
   último crasheo (clase y stack sin mensajes). Persistente y seguro.
4. **Aligerado, solo español**: `resConfigs("es")`, exclusiones de
   packaging seguras y Go con `-ldflags -s -w`. Antes 6.487.644 bytes
   (turbo1); `resources.arsc` 1.349.716 → 543.016 en compilación local
   previa a latencia/Turbo (APK local 5.679.724). Tamaño final del
   artefacto de Actions con todo el lote: 5.715.424 bytes.
5. **Latencia «Respuesta WG ≈ X ms»** junto a cada túnel: handshake
   Noise IK real con las claves del propio túnel (BLAKE2s propio
   verificado contra vectores/hashlib en desarrollo), nunca llamada
   ping; estados midiendo/sin respuesta/error DNS/error; refresco al
   abrir la lista con caché de 60 s y manual en el menú; túnel activo
   no se sondea (roaming); timeout 1,8 s, 2 intentos, máx. 3 sondas a
   la vez, DNS fuera de la medición. La iniciación no usa la
   PresharedKey (la mezcla el responder): una respuesta prueba que el
   endpoint contesta, no que la PSK sea correcta. «Sin respuesta» no
   prueba servidor caído.
6. **Modo Turbo automático**: pantalla en Ajustes/menú para elegir
   juegos instalados (uno o varios), túnel y armar; permisos una sola
   vez con guía (VPN, acceso de uso, batería sin restricción,
   notificaciones). Servicio en primer plano vigila el primer plano
   con UsageStats cada 1 s; al abrir un juego elegido sube el túnel
   capturando todo y el TUN filtrante en
   `tunnel/tools/libwg-go/api-android.go` (envolviendo el TUN real, no
   socketpair) solo deja pasar flujos del juego según
   `getConnectionOwnerUid` con caché; resto bloqueado (fail closed,
   incluidos fragmentos, ICMP y flujos sin atribuir). Al salir del
   juego, gracia de 5 s y restauración automática del estado anterior.
   Motor wireguard-go intacto; con Turbo apagado, comportamiento
   normal intacto. Límites honestos: transición 1–2 s al abrir el
   juego; si Android mata WG Turbo a la fuerza, sin lockdown del
   sistema las demás apps pueden recuperar Internet; DNS del sistema
   puede no atribuirse al juego y quedar bloqueado (se usa el DNS de
   la config o 1.1.1.1 de respaldo dentro del túnel).
7. **Firma estable + actualizador interno: NO hecho en este lote.**
   Exige guardar la llave como secreto de Actions y custodiarla, algo
   que no se puede resolver de forma segura y verificable desde aquí
   sin un paso/decisión de Saw. No se improvisó ninguna llave. turbo2
   sigue con firma debug temporal de CI y su certificado es **distinto**
   al de turbo1 (verificado con apksigner en ambos APK): **no instala
   encima**; hay que desinstalar turbo1 antes y se pierden los
   túneles/ajustes guardados dentro de WG Turbo (no la WireGuard
   oficial, ni el Manager, ni archivos `.conf` externos). Avisado a
   Saw en la entrega por Telegram.

### Pendiente de prueba en el S20 FE

Compartir desde Manager actualizado y otra app, modal compacto,
nombres especiales, copiar diagnóstico, latencia junto a túneles y
refresco manual, Turbo con CODM (solo el juego con Internet, otra app
bloqueada, salida y restauración), instalación encima o desinstalación
previa según firma.

## Firma estable (aprobada por Saw el 2026-12-13; secretos creados el 2026-12-14)

- Saw aprobó la llave estable. Keystore PKCS12 generado fuera del repo
  (RSA 4096, alias `wg-turbo`, validez 10000 días); certificado público
  SHA-256: `F1:2E:A9:22:D1:07:BD:A4:81:A7:1D:AB:C3:90:FB:13:65:C9:6A:07:64:7E:C8:5F:9B:42:79:4A:E7:F6:D7:7A`.
- Custodia: el keystore y sus contraseñas solo vivirán como secretos de
  Actions (`WG_TURBO_KEYSTORE_BASE64`, `WG_TURBO_KEYSTORE_PASSWORD`,
  `WG_TURBO_KEY_ALIAS`, `WG_TURBO_KEY_PASSWORD`) y en una copia de
  respaldo cifrada entregada a Saw. Nunca en el repo, el chat ni Telegram.
- Gradle (`ui/build.gradle.kts`) firma `release` con `releaseStable`
  desde variables de entorno inyectadas por el workflow; si falta
  cualquier secreto, la compilación release falla (sin caída a debug).
  El workflow verifica con apksigner que el certificado es el esperado.
- Verificación local: firma de una copia temporal de turbo2 con la
  llave nueva y `apksigner verify` OK con el certificado de arriba;
  respaldo cifrado descifrado de prueba OK. Sin versión nueva y nada
  probado en el teléfono en este paso.
- Los 4 secretos fueron creados y verificados en GitHub Actions el
  2026-12-14 mediante token temporal fine-grained de un solo repo con
  permiso Secrets, guardado por Saw en tarjeta segura; valores nunca
  en repo, chat ni Telegram. Pendiente: revocar ese token temporal y
  la primera compilación con la llave en el próximo lote aprobado
  (no se compiló versión nueva en este paso). La primera
  versión firmada con esta llave no instalará encima de turbo2: última
  desinstalación; desde ahí, encima conservando túneles y ajustes.


- Ejecución #6 de Actions verificada el 2026-12-14 (run
  `49290521528`, commit `30f202099bb4643af08993bf5d2b65716a75e4e5`,
  éxito en 5m 40s): el workflow ya inyecta los secretos y firma con
  la llave estable. Artefacto descargado y verificado: APK
  5.719.520 bytes, SHA-256
  `b92dde6741b54360d936cffcf361c9721e0d4c30bc5b228f97c5f873abdc6f6d`,
  paquete `com.gennis.wgturbo`, versión `1.0.20260315-turbo2` (521),
  solo `lib/arm64-v8a/`, certificado SHA-256
  `F1:2E:A9:22:D1:07:BD:A4:81:A7:1D:AB:C3:90:FB:13:65:C9:6A:07:64:7E:C8:5F:9B:42:79:4A:E7:F6:D7:7A`
  exacto. Es la misma turbo2 refirmada: no entregada como versión
  nueva. Pendiente revocar el token temporal.

## Lote turbo3 (1.0.20260315-turbo3, build 522) — preparado en local 2026-12-14

Orden de Saw: paquete seguro de aligerado + retirar QR, root/kernel,
huella y TV. **Preparado en local; no subido, no compilado en Actions
y nada probado en el teléfono.** No compilar en Actions hasta que el
workflow remoto inyecte los secretos de firma estable (sigue sin
actualizar en remoto; la integración no tiene permiso workflows).

Cambios locales:
- `useLegacyPackaging = true`: librerías nativas comprimidas en el
  APK y extraídas al instalar (auditoría: −2.153.285 bytes de
  descarga medidos sobre turbo2; +~1,34 MB instalados).
- Recursos solo `es` + densidad `xxhdpi` (S20 FE) y exclusión de
  `kotlin/*.kotlin_builtins` del empaquetado.
- QR retirado: dependencia ZXing/journeyapps, botón «Escanear desde
  código QR», escaneo desde archivo imagen, CaptureActivity, permiso
  CAMERA y código asociado. Importación por archivo/compartir/modalito
  intacta.
- Backend kernel/root retirado: `WgQuickBackend`, `RootShell`,
  `ToolsInstaller`, targets CMake `libwg.so`/`libwg-quick.so`,
  preferencias de kernel/herramientas/múltiples túneles/restaurar al
  arrancar y `BootShutdownReceiver`. Queda solo `GoBackend` userspace.
  `toWgQuickString()` se conserva: es la serialización de la config,
  no el backend.
- Biometría retirada: dependencia y puerta de huella al ver la clave
  privada y al exportar zip (ahora directo, por orden de Saw).
- TV retirada: `TvMainActivity`, layouts/banner/leanback y tema TV.
- Versión `1.0.20260315-turbo3`, versionCode 522 en
  `gradle.properties`.
- Modo Turbo, latencia ms, importación y diagnóstico sin cambios de
  comportamiento buscados; referencias cruzadas revisadas por grep.

Pendiente para compilar una sola vez: actualizar
`.github/workflows/build-apk.yml` en remoto (por la web con la sesión
de Saw) para inyectar los 4 secretos como variables
`WG_TURBO_KEYSTORE_PATH/PASSWORD/ALIAS/KEY_PASSWORD`, decodificar el
keystore base64 a un archivo temporal y verificar el certificado con
apksigner; después subir este lote y compilar. La primera versión con
llave estable no instalará encima de turbo2 (última desinstalación).

### Añadido al lote turbo3: notificación permanente del Modo Turbo

Pedido por Saw el 2026-12-14, mismo lote y una sola compilación.
Turbo2 ya traía servicio en primer plano con notificación ongoing de
ID estable (5201) y canal propio `wg_turbo`, pero texto estático y sin
acción. Completado en local en `TurboService.kt`:
- Al armar/activar: notificación permanente no descartable (ongoing,
  ID estable sin duplicados, canal propio con descripción, sin badge),
  texto con estado: en espera (nº de juegos y túnel) o aislando
  (juego y túnel activos), actualizada al empezar/terminar el
  aislamiento con el mismo ID.
- Acción «Desactivar» en la notificación: desarma, restaura el estado
  anterior si estaba aislando, retira la notificación
  (`STOP_FOREGROUND_REMOVE` + cancel) y para el servicio. Tocar la
  notificación abre la pantalla Turbo para activar/desactivar.
- Al desactivar desde la app o la notificación, la notificación se
  quita. Servicio en primer plano `specialUse` + START_STICKY para que
  Samsung no lo duerma en lo razonable; límites honestos de turbo2
  siguen vigentes (si Android lo mata a la fuerza, sin lockdown las
  demás apps pueden recuperar Internet).
- Preparado local, no compilado en Actions ni probado en teléfono.

### Verificación local turbo3 (debug, solo prueba)

- `:ui:assembleDebug` **BUILD SUCCESSFUL** en local (offline, Maven
  local de la toolchain; varios intentos cortados por timeout del
  sandbox antes de completar, sin errores de código salvo un
  `else ""` perdido en VersionPreference, corregido).
- APK debug local: 10.233.415 bytes (sin minificar; no es medición de
  entrega), paquete `com.gennis.wgturbo.debug`, versión
  `1.0.20260315-turbo3-debug` (522).
- Librerías en el APK: solo `libwg-go.so` (3.376.464 → 1.450.895
  comprimida, legacy packaging verificado) y
  `libdatastore_shared_counter.so`; sin `libwg.so`/`libwg-quick.so` y
  sin `kotlin_builtins`.
- Densidad: `resConfigs("es", "xxhdpi")` declarado; el debug sin
  shrinkResources aún empaqueta otras densidades, así que el filtrado
  xxhdpi queda por verificar en el release de Actions (auditoría:
  ~65 KB). `:ui:processReleaseResources` local también OK.
- Nada probado en el teléfono.

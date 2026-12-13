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
- **Nada publicado todavía**: sin fork, sin push, sin artefacto de
  Actions, sin APK entregado a Saw.

## Estado por función / pieza

| Pieza | Estado | Detalle |
|---|---|---|
| Memoria del proyecto (`docs/PROJECT_MEMORY/`) | Implementado | MASTER, CURRENT_STATE y NEXT_STEPS creados el 2026-12-13 en commit local `ee88d051`; sin push (fork bloqueado) |
| Workflow de Actions (`.github/workflows/build-apk.yml`) | Implementado, sin verificar | Escrito el 2026-12-13; nunca ejecutado (no hay fork ni push). Compila `assembleRelease` firmado con llave debug temporal: ver firma abajo |
| Identidad: paquete `com.gennis.wgturbo`, etiqueta «WG Turbo», versión `1.0.20260315-turbo1` (520) | Implementado; verificado en APK local, no en teléfono | Commit local `edc923ba`. Namespace se mantiene `com.wireguard.android` (R/BuildConfig); solo cambia applicationId |
| Actualizador oficial desactivado | Implementado, sin verificar en teléfono | Commit `edc923ba`: sin `monitorForUpdates`, sin `REQUEST_INSTALL_PACKAGES` ni receiver. El código de Updater queda inerte (Snackbar en estado Complete) |
| Función 4: arm64-v8a exclusivo (`abiFilters`) | Implementado y verificado en APK local | Commit `edc923ba`: abiFilters en ui y tunnel, NDK 27.2.12479018 y CMake 3.31.6 fijados. APK local de prueba contiene solo `lib/arm64-v8a/` (ver verificación abajo) |
| Función 1: abrir/compartir `.conf` directo | Implementado, sin verificar en teléfono | Commits locales `0c9708af` + `70847ef8` (corrección de compilación): VIEW/SEND/SEND_MULTIPLE, `text/plain` + `application/octet-stream` + zip, `Config.parse`, límites de tamaño, confirmación sin claves, duplicados con sustitución opcional. Nada probado en el S20 FE |
| Función 2: Modo Turbo automático | Aprobado, pendiente | Diseño detallado en `MASTER.md` §9. Sin código. El punto crítico (interponer el filtro sin sustituir wireguard-go) exige spike antes de construir |
| Función 3: latencia «Respuesta WG ≈ X ms» | Aprobado, pendiente | Diseño en `MASTER.md` §10. Sin código, sin sonda probada contra ningún servidor |
| Firma | Pendiente de decisión | Debug de momento. La llave debug del runner de Actions es efímera: cada artefacto puede firmar distinto y no instalar encima del anterior. Llave estable como secreto de Actions pendiente de decisión de Saw |
| Publicación (fork + push + Actions) | Pendiente, bloqueado | Ver bloqueos |
| Pruebas en el Samsung Galaxy S20 FE 5G | Pendiente | Ninguna. Ni instalación, ni importación `.conf`, ni Turbo, ni latencia están verificados en el dispositivo |

## Lote 1 cerrado en local (2026-12-13), pendiente de publicar

Alcance cumplido en commits locales sobre `e7b3a3c`: `edc923ba`
(fundación), `0c9708af` (función 1), `ee88d051` (memoria + workflow) y
`70847ef8` (corrección de compilación en ImportActivity). Sin fork, sin
push, sin artefacto de Actions y sin APK entregado a Saw: la entrega
será por Actions cuando Saw inicie sesión en GitHub.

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

1. **Fork bloqueado esperando inicio de sesión de Saw en GitHub.** El
   espejo `WireGuard/wireguard-android` no da permiso de escritura y no
   existe fork previo en su cuenta; el intento por la integración de
   GitHub falló con 403 «Resource not accessible by integration» y el
   fork por navegador espera que Saw inicie sesión en la tarjeta
   segura. Sin fork no hay push de `personalizado` ni Actions.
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

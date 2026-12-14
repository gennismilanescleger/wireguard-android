# WG Turbo — Memoria maestra del proyecto

> Fuente de verdad del proyecto junto con el código de este repositorio.
> Antes de trabajar hay que leer este documento, `CURRENT_STATE.md` y
> `NEXT_STEPS.md`, y contrastarlos con el código real. Si el código y la
> memoria discrepan, se investiga y se corrige la memoria; no se asume que
> la memoria manda sobre los hechos.
>
> Última actualización: 2026-12-13. Base: WireGuard Android oficial
> (espejo `WireGuard/wireguard-android`), rama `master`, commit
> `e7b3a3c118836e112620b1302a8ba1873ad4daac` (2026-03-17), versión
> upstream 1.0.20260315 (versionCode 519). Rama local de trabajo:
> `personalizado`. Auditoría previa: `AUDITORIA_FASE1.md` (fuera del repo,
> en la carpeta de trabajo de Saw; resumen incorporado aquí).

## 1. Objetivo

WireGuard Android personalizado para el **Samsung Galaxy S20 FE 5G** de
Saw, con cuatro funciones y ninguna más (sección 4). No es un producto
para terceros, no se publica en tiendas y no se reconstruye la app: se
parte del código oficial y se modifica lo mínimo necesario.

## 2. Decisiones aprobadas por Saw (no reabrir sin su aprobación)

| Tema | Decisión |
|---|---|
| Dispositivo destino | Samsung Galaxy S20 FE 5G, único objetivo |
| Arquitectura APK | Solo **arm64-v8a**; sin ARMv7, x86, x86_64 ni APK universal |
| Paquete propio | `com.gennis.wgturbo`, para convivir con la WireGuard oficial instalada |
| Etiqueta visible | «WG Turbo» |
| Primera versión propia | `1.0.20260315-turbo1`, versionCode **520** |
| Motor VPN | **No reconstruir ni sustituir** wireguard-go ni el protocolo/criptografía WireGuard |
| Servicios externos | Sin Firebase, backend, cuentas, paneles, publicidad ni telemetría; datos locales |
| Actualizador oficial | **Desactivado** (descarga de `download.wireguard.com` y podría pisar las modificaciones) |
| `.conf` directo | Acepta aparecer para `text/plain` (y `application/octet-stream`) al abrir/compartir, con validación y confirmación previas |
| Modo Turbo | **Automático, tipo kill switch, con cortafuegos interno**. Saw rechazó expresamente el lockdown manual de Ajustes: ejemplo aprobado — abre CODM y solo ese juego tiene conexión (por WireGuard) mientras las demás apps quedan desconectadas; al salir del juego, la red normal se restaura sola |
| Permisos Turbo | Una sola vez al principio: VPN, acceso de uso (UsageStats) y batería sin restricción; después, automático |
| Latencia | Handshake Noise IK real con las claves del túnel, etiquetado «Respuesta WG ≈ X ms»; nunca llamarlo ping; no sondear el túnel activo |
| Compilación | GitHub Actions (no en el teléfono); verificación local solo como prueba, nunca como entrega |
| Firma | **Llave estable aprobada por Saw el 2026-12-13** (certificado SHA-256 `F1:2E:A9:22:D1:07:BD:A4:81:A7:1D:AB:C3:90:FB:13:65:C9:6A:07:64:7E:C8:5F:9B:42:79:4A:E7:F6:D7:7A`); keystore solo como secretos de Actions y respaldo cifrado de Saw, nunca en el repo. Primera versión con ella: última desinstalación; desde ahí instala encima |
| Trabajo por lotes | Lote 1: memoria, identidad, updater off, abiFilters, workflow, función 1 completa. Lote 2: Turbo + latencia |

Cualquier cambio a esta tabla (paquete, alcance, motor, lockdown manual,
nuevas funciones, servicios externos) exige aprobación expresa nueva de
Saw y queda registrado aquí con fecha.

## 3. Fuera de alcance

- Nuevas funciones fuera de las cuatro aprobadas.
- Backend, cuentas, sincronización, analítica, publicidad.
- Soporte a otros dispositivos/arquitecturas o publicación en tiendas.
- Reescribir la interfaz, el editor de túneles o el motor.
- Eliminar funciones originales (importación por selector/QR/zip, tile de
  ajustes rápidos, TV, backend kernel/root) salvo que una decisión
  aprobada lo exija (p. ej. el actualizador) y quede documentado.

## 4. Las cuatro funciones

1. **Abrir/compartir `.conf` directo** (lote 1): `ACTION_VIEW` y
   `ACTION_SEND` con MIME `text/plain` y `application/octet-stream`,
   validación completa con `Config.parse`, confirmación previa sin
   mostrar claves, nunca auto-activar. Diseño en la sección 8.
2. **Modo Turbo automático** (lote 2): cortafuegos interno tipo kill
   switch con detección automática del juego en primer plano. Diseño en
   la sección 9.
3. **Latencia por endpoint** (lote 2): «Respuesta WG ≈ X ms» junto a cada
   túnel, medida con handshake Noise IK real. Diseño en la sección 10.
4. **APK solo arm64-v8a** (lote 1): `abiFilters` y verificación de que el
   APK solo contiene `lib/arm64-v8a/`.

## 5. Arquitectura base (upstream, verificada en auditoría Fase 1)

Dos módulos Gradle (`settings.gradle.kts`):

- **`ui`** (aplicación, Kotlin, ~57 archivos `.kt`): actividades
  (`MainActivity`, `TunnelCreatorActivity`, `SettingsActivity`,
  `TvMainActivity`…), fragmentos de lista/detalle/editor de túneles,
  DataBinding + ViewBinding, coroutines, AndroidX (appcompat, material,
  biometric, datastore-preferences), ZXing para QR. `Application.kt`
  elige backend; `model/TunnelManager.kt` y `model/ObservableTunnel.kt`
  llevan el estado; las configs se guardan como archivos `<nombre>.conf`
  en `filesDir` (`configStore/FileConfigStore.kt`).
- **`tunnel`** (librería, Java, ~24 archivos `.java`): modelo de
  configuración (`config/Config.java`, `Interface.java`, `Peer.java`,
  `InetEndpoint.java`), criptografía (`crypto/Curve25519.java`,
  `KeyPair.java`) y backends (`backend/GoBackend.java` userspace sin
  root, `backend/WgQuickBackend.java` módulo kernel con root, interfaz
  común `backend/Backend.java`).

Hechos de compilación upstream (auditoría 2026-12-13):

- Gradle 9.3.1 (wrapper con SHA-256 fijado), AGP 9.1.0
  (`gradle/libs.versions.toml`), Java 17 con core library desugaring,
  `compileSdk = 36`, `minSdk = 24` en ambos módulos. **No hay
  `targetSdk` declarado**: hay que verificar el valor efectivo en el
  manifiesto fusionado en la primera compilación (afecta a permisos y a
  tipos de servicio en primer plano del lote 2).
- Nativo vía CMake (`tunnel/tools/CMakeLists.txt`), tres artefactos por
  ABI: `libwg-go.so` (wireguard-go compilado con Go **1.24.3**, que el
  propio `tunnel/tools/libwg-go/Makefile` descarga de `dl.google.com`
  con verificación SHA-256 y parchea; necesita red y `flock` en CI),
  `libwg.so` y `libwg-quick.so` (C de wireguard-tools). Ya compila con
  `ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON` (páginas de 16 KB).
- Submódulos (`.gitmodules`): `tunnel/tools/wireguard-tools` @
  `e2ecaaa739144997ccff89d6ad6ec81698ea6ced` (v1.0.20250521) y
  `tunnel/tools/elf-cleaner` @ `7efc05090675ec6161b7def862728086a26c3b1f`.
  El checkout de CI debe ser con submódulos recursivos.
- **No hay `ndkVersion` fijado upstream** ni versión de CMake fijada: sin
  fijarlas, la compilación no es reproducible y AGP puede usar/descargar
  su NDK por defecto ignorando el instalado por el workflow. Fijarlas es
  tarea del lote 1 (ver `NEXT_STEPS.md`).
- Tipos de build upstream: `debug` (sufijo de paquete `.debug` y de
  versión `-debug`), `release` (minify + shrinkResources, **sin
  signingConfig: el APK sale sin firmar**) y `googleplay` (release sin
  `REQUEST_INSTALL_PACKAGES`). La tensión debug/release para el artefacto
  de CI está documentada en el workflow y en `CURRENT_STATE.md`.
- El paquete se define en un solo sitio (`wireguardPackageName` en
  `gradle.properties`) y se propaga a namespace, applicationId y rutas
  nativas de sockets (`ANDROID_PACKAGE_NAME` en CMake, con sufijo
  `.debug` en el tipo debug). Cambiarlo ahí es la vía aprobada para
  `com.gennis.wgturbo`; versión en `wireguardVersionName/Code` del mismo
  archivo.
- La base ya soporta apps por túnel (`IncludedApplications` /
  `ExcludedApplications` en `Interface`, aplicadas por `GoBackend` con
  `addAllowedApplication`/`addDisallowedApplication`; `WgQuickBackend`
  las ignora). Esto **no** basta para el Turbo (sección 9.1).

## 6. Licencias

- Proyecto principal **Apache-2.0**: `COPYING` raíz, cabeceras SPDX en el
  código propio y POM Maven del módulo `tunnel`.
- **GPL-2.0** en las herramientas nativas del submódulo `wireguard-tools`
  (mayoría `GPL-2.0 OR MIT`; `src/wg-quick/android.c` GPL-2.0 a secas).
  Esos binarios (`libwg.so`, `libwg-quick.so`) van dentro del APK: al
  distribuirlo hay que cumplir Apache-2.0 (avisos) **y** GPL-2.0 (fuente
  correspondiente disponible; el fork público con submódulos lo cubre).
- `elf-cleaner` es GPL-3.0 pero es herramienta de compilación del host;
  no se empaqueta en el APK.
- `wireguard-go` entra como dependencia Go
  (`golang.zx2c4.com/wireguard` en `tunnel/tools/libwg-go/go.mod`); su
  licencia no está en este repo y hay que verificarla antes de
  distribuir fuera del uso personal de Saw.
- No retirar avisos de copyright/licencia upstream al modificar archivos.

## 7. Reglas de trabajo y vocabulario de estados

- **No inventar operaciones ni verificaciones.** Nada se declara probado
  sin evidencia (salida de compilación, artefacto de Actions, prueba en
  el S20 FE). «Compila» no es «funciona en el teléfono».
- Cada función/cambio se clasifica siempre en uno de estos estados:
  **propuesto** (idea sin aprobar), **aprobado** (Saw lo decidió, sin
  implementar), **implementado** (código escrito, sin verificar),
  **verificado** (con evidencia concreta, indicando cuál) o
  **pendiente** (bloqueado o por hacer, indicando por qué).
- Memoria acumulativa y trazable: decisiones, aprobaciones, cambios,
  pruebas y versiones se registran en `docs/PROJECT_MEMORY/` en el mismo
  lote en que ocurren. `CURRENT_STATE.md` refleja el presente;
  este archivo, lo estable.
- No tocar el motor wireguard-go, la criptografía ni el protocolo sin
  aprobación expresa. Si el diseño Turbo exigiera tocar la capa de
  pegamento nativa (sección 9.4), se pide aprobación antes, explicando
  que el motor en sí no se sustituye.
- Sin commits, push, fork ni publicaciones sin autorización de Saw para
  ese paso concreto. El fork está bloqueado esperando su inicio de
  sesión en GitHub (ver `CURRENT_STATE.md`).
- Entrega de APK solo desde GitHub Actions, con cambios, limitaciones,
  tamaño, arquitectura, enlace al artefacto, commit e instrucciones de
  instalación. Una compilación local es solo prueba interna.
- Nunca registrar claves privadas/preshared, configs completas ni
  endpoints sensibles de Saw en memoria, logs o informes. En la UI de
  confirmación tampoco se muestran claves.
- Trabajo por listas/lotes: se prepara el lote completo y se compila una
  versión cuando Saw lo apruebe, no por cada cambio suelto.

## 8. Función 1 — Abrir/compartir `.conf` directo (lote 1)

### Problema upstream

Hoy solo se importa desde dentro de la app (selector `GetContent` con
`*/*`, QR por cámara o desde imagen). `util/TunnelImporter.kt` exige
extensión `.conf`/`.zip`, parsea con `Config.parse(InputStream)` y crea
el túnel directamente, sin confirmación. El manifiesto no declara
`ACTION_VIEW`/`ACTION_SEND`: Android no ofrece la app al tocar un `.conf`
ni aparece en Compartir. Además `.conf` no tiene MIME propio: según la
app de origen llega como `text/plain`, `application/octet-stream` o
incluso `*/*`, y filtrar por extensión con `pathPattern` es poco fiable
con URIs `content://` (ruta opaca, sin nombre de archivo).

### Diseño aprobado

- Actividad nueva exportada de importación con intent-filters:
  - `ACTION_VIEW` + `CATEGORY_DEFAULT`, esquemas `content` y `file`,
    MIME `text/plain` y `application/octet-stream`.
  - `ACTION_SEND` + `CATEGORY_DEFAULT`, mismos MIME (URI en
    `EXTRA_STREAM`).
  - Consecuencia aceptada por Saw: la app aparecerá también al abrir
    archivos de texto normales. La validación rechaza lo que no sea una
    config WireGuard válida y siempre hay confirmación previa.
  - `ACTION_SEND_MULTIPLE` y `.zip` por intent quedan fuera del lote 1
    (la importación interna de zip se conserva intacta); añadirlos exige
    decisión nueva y protección anti zip-bomb.
- Leer y copiar los bytes **en el acto** dentro de la actividad: el URI
  llega con concesión temporal de lectura
  (`FLAG_GRANT_READ_URI_PERMISSION`/`ClipData`); no asumir acceso
  posterior ni permiso persistente.
- Límite de tamaño de archivo antes de parsear (una config legítima es
  de pocos KB); rechazo claro si se supera.
- Validación completa reutilizando `Config.parse`; refactorizar
  `TunnelImporter` para separar «parsear» de «crear» sin romper la
  importación original (selector, QR, zip).
- **Confirmación previa obligatoria** (una actividad exportada acepta
  configs de cualquier app, y una config controla por dónde sale el
  tráfico): nombre propuesto editable (de `DISPLAY_NAME` saneado, con
  alternativa si no hay nombre), endpoint(s), AllowedIPs y DNS.
  **Nunca mostrar claves** privada/preshared. Nunca auto-activar el
  túnel importado.
- Duplicados: `FileConfigStore.create` falla si el nombre existe;
  ofrecer renombrar o cancelar (sustituir solo con confirmación
  explícita adicional si se implementa; por defecto, no sustituir en
  silencio).
- Errores de parseo/lectura: mensaje claro, sin crear nada parcial y sin
  filtrar el contenido del archivo en logs.

### Verificación exigida (pendiente hasta probarla en el S20 FE)

Abrir `.conf` desde Archivos, Telegram y WhatsApp (cada origen entrega
MIME/nombre distintos), compartir hacia WG Turbo, texto no-WireGuard
rechazado, config inválida rechazada, duplicado, cancelación sin crear,
y que la importación original sigue funcionando.

## 9. Función 2 — Modo Turbo automático (lote 2)

### 9.1 Por qué no basta lo que ya existe, y por qué no lockdown manual

- Con `IncludedApplications` (lista de permitidas) solo esas apps usan la
  VPN y **las demás salen directas** por la red del sistema: eso es split
  tunneling, no aislamiento. Es justo lo contrario de lo pedido.
- El aislamiento del sistema (Always-on + «Bloquear conexiones sin VPN»)
  sí bloquea todo lo que no use la VPN, pero **una app normal no puede
  activarlo**: son interruptores del usuario en Ajustes (la API
  `DevicePolicyManager.setAlwaysOnVpnPackage(..., lockdownEnabled)`
  exige ser device/profile owner). Además es global y persistente: con
  lockdown activo y sin túnel, el teléfono queda sin red, y no se
  enciende/apaga solo al abrir/cerrar un juego.
- Saw rechazó ese camino manual. Por tanto el Turbo es un **cortafuegos
  interno**: la propia app captura todo el tráfico y decide paquete a
  paquete qué pasa a WireGuard y qué se descarta. Es el enfoque de los
  cortafuegos sin root, combinado con el túnel WireGuard en la misma
  app y con detección automática del juego.

### 9.2 Flujo aprobado (armado → juego → restauración)

1. **Armado** (una vez): Saw elige túnel Turbo y lista de juegos,
   concede los permisos de una sola vez (VPN, acceso de uso, batería sin
   restricción) y arma el modo. Queda un servicio en primer plano
   vigilando, con notificación visible y acción de detener. Armar no
   levanta la VPN todavía: la red normal sigue intacta.
2. **Detección**: el servicio observa el primer plano con
   `UsageStatsManager` (eventos de actividad reanudada / paso a primer
   plano, sondeo con intervalo y antirrebote a ajustar por batería y
   latencia de detección). Cuando un juego elegido pasa a primer plano,
   se activa el aislamiento sin que Saw toque nada.
3. **Aislamiento activo**: se establece la VPN capturando **todo** el
   tráfico (rutas por defecto IPv4 e IPv6, sin lista de apps
   permitidas/excluidas salvo la propia app, ver 9.3) y el cortafuegos
   filtra por UID dueño de cada flujo: los paquetes del juego se
   entregan a wireguard-go; los de cualquier otra app se **descartan**
   (sin respuesta: para esas apps es como quedarse sin conexión, que es
   lo pedido). Si el handshake WireGuard falla o el endpoint no
   responde, todo sigue descartado: **sin caída a conexión directa**
   (fail-closed mientras el proceso vive).
4. **Salida y restauración**: cuando el juego deja el primer plano más
   allá de un periodo de gracia corto (para no cortar por una
   notificación, el panel rápido o un overlay), se desmonta la VPN de
   captura total y se restaura el estado anterior: si había un túnel
   normal activo antes del Turbo, se restablece; si no, red normal sin
   VPN. El servicio sigue armado esperando la próxima partida hasta que
   Saw lo desarme.
5. **Parada manual** siempre disponible (notificación y pantalla Turbo),
   con la misma restauración.

### 9.3 Diseño del cortafuegos interno

- **Captura total**: `VpnService.Builder` con direcciones del túnel
  elegido, DNS de su config, MTU de su config (o el calculado upstream)
  y rutas `0.0.0.0/0` y `::/0` aunque los AllowedIPs del peer sean más
  estrechos: capturar de más y descartar es lo que impide fugas.
  Paquetes del juego hacia destinos fuera de los AllowedIPs de ningún
  peer se descartan (no salen directos); si la config es split-tunnel,
  la UI debe avisarlo al armar. Si la config no tiene IPv6, se captura
  `::/0` igualmente y se descarta todo IPv6 (juego incluido) antes que
  dejarlo fugarse; la UI lo advierte.
- **Exclusión de la propia app**: el transporte UDP de wireguard-go, la
  resolución DNS del endpoint y la sonda de latencia deben salir fuera
  de la VPN o habría un bucle. Vía prevista: excluir el propio paquete
  de la VPN (como ya hace el backend upstream, a confirmar en código) o
  `VpnService.protect()` donde el socket sea nuestro. Consecuencia
  honesta: WG Turbo misma sí tiene red durante el Turbo; ninguna otra
  app la tiene. No debe usarse esa vía para dar red a terceros.
- **Atribución por flujo**: por cada paquete saliente nuevo se extrae la
  5-tupla (protocolo, IP/puerto origen y destino) y se resuelve el UID
  dueño con `ConnectivityManager.getConnectionOwnerUid(...)`
  (API 29+; verificar nivel del S20 FE). La decisión se cachea en una
  tabla de flujos en memoria (5-tupla → UID, permitir/descartar,
  caducidad): no se consulta por paquete. TCP caduca con FIN/RST o
  inactividad; UDP, con timeout de inactividad. El tráfico de retorno
  se autoriza por la tabla de flujos (y, si hace falta, por consulta
  inversa) antes de escribirlo en el TUN; retorno sin flujo conocido se
  descarta.
- **Flujos sin atribuir** (`INVALID_UID`, ICMP, multicast/broadcast,
  tráfico del sistema, DNS del sistema/Private DNS, comprobaciones de
  conectividad): por defecto **descartar** (fail-closed). Hay que probar
  en el teléfono qué se rompe con eso (validación de red Wi-Fi/datos,
  portal cautivo, cambio de red) y documentarlo; cualquier excepción
  para UIDs del sistema exige decisión expresa, porque es una vía de
  fuga.
- **Solo cabeceras**: el filtro inspecciona cabeceras IP/TCP/UDP para
  atribuir y enrutar. No se registra payload, ni destinos, ni se guarda
  historial de flujos fuera de la tabla en memoria.
- **Rendimiento**: bucles de lectura/escritura dedicados (TUN ↔ motor),
  sin asignaciones por paquete en el camino caliente, colas acotadas
  con descarte antes que bloqueo, MTU coherente para no fragmentar.
  Coste esperado: algo de latencia y batería frente al TUN directo;
  medirlo en el S20 FE con CODM antes de declarar el modo usable.

### 9.4 El punto técnico crítico: interponer el filtro sin sustituir el motor

Upstream, el fd del TUN establecido se entrega directamente a
wireguard-go, que lee/escribe paquetes IP. Para filtrar hay que
interponerse: la app lee del TUN real, filtra, y entrega los paquetes
permitidos al motor; y al revés con el retorno. Vías, en orden de
preferencia, a validar con un prototipo (spike) antes de construir el
resto:

1. **Fd virtual tipo socketpair** entregado al motor en lugar del TUN:
   si la capa TUN de wireguard-go en Android solo hace read/write de
   paquetes IP sobre el fd (sin ioctls específicos de TUN tras el
   establecimiento), un socket de datagramas conserva los límites de
   paquete y el motor no cambia ni una línea. Riesgos a comprobar:
   modo no bloqueante/epoll, tamaño máximo de paquete, semántica de
   cierre, MTU, rendimiento.
2. **Adaptador fino de paquetes** en la capa de pegamento (JNI/Go de
   `tunnel/tools/libwg-go`) que exponga entrada/salida de paquetes al
   filtro manteniendo intactos protocolo, criptografía y motor. Toca
   código nativo de pegamento: exige aprobación expresa de Saw
   explicando que no se sustituye el motor.
3. Descartado: proxy TCP/UDP tipo tun2socks con sockets `protect()` —
   esos sockets saldrían directos, no por WireGuard; y reimplementar
   WireGuard en Kotlin/Java queda prohibido por decisión aprobada.

Si ninguna vía funciona con fiabilidad, se informa a Saw con evidencia
antes de seguir; no se vende un split tunneling como Turbo.

### 9.5 Componentes a crear (lote 2)

- Pantalla/estado Turbo en `ui`: elegir túnel, elegir juegos
  (reutilizar el selector de apps existente), armar/desarmar, estado
  (armado, aislando, error, restaurando) y avisos honestos (config
  split, sin IPv6, permisos que faltan).
- Preferencias locales Turbo (DataStore): túnel elegido, paquetes de
  juegos (el UID se resuelve en tiempo de ejecución; ojo con perfiles
  de trabajo/usuario secundario), periodo de gracia si se hace
  ajustable.
- Servicio monitor en primer plano: UsageStats, máquina de estados
  (desarmado → armado → aislando → gracia → restaurando), notificación
  con detener, restauración del estado previo. Verificar requisitos de
  tipo de servicio en primer plano según `targetSdk` efectivo y versión
  de Android del S20 FE; si el sistema exige un permiso más (p. ej.
  notificaciones en API 33+), se pide una sola vez y se documenta.
- Servicio VPN Turbo (o ruta Turbo sobre el backend existente forzando
  `GoBackend`; `WgQuickBackend`/root queda fuera del Turbo): captura
  total, exclusión propia, establecimiento con la config elegida
  modificada solo en memoria (nunca reescribir el `.conf` guardado).
- Motor de filtrado: lector TUN, tabla de flujos, resolvedor de UID,
  puente hacia/desde wireguard-go según 9.4, contadores locales
  (permitidos/descartados) sin registrar destinos.
- Arranque tras reinicio: **no** rearmar automáticamente salvo decisión
  expresa de Saw (pendiente de preguntar).

### 9.6 Riesgos y límites honestos del Turbo

- **Si Android/Samsung mata el proceso, el aislamiento se cae** y las
  demás apps recuperan red: sin lockdown del sistema no hay garantía
  anti-fugas ante muerte del proceso. Mitigaciones (servicio en primer
  plano, batería sin restricción, sacar la app de «apps en suspensión»
  de One UI, reinicio del servicio si el sistema lo permite) reducen la
  probabilidad, no la eliminan. Esto se le dice a Saw tal cual.
- **Vías de fuga residuales a probar**: apps que fijan su tráfico a una
  red concreta (`bindProcessToNetwork`/solicitudes de red) pueden
  saltarse la VPN; Private DNS (DoT) y DNS del sistema; conexiones ya
  establecidas antes de levantar la captura; tethering/hotspot (los
  clientes no pasan por la VPN del teléfono); perfiles de trabajo;
  tráfico de sistema privilegiado. Cada una se prueba o se declara no
  probada.
- **Detección de primer plano**: UsageStats tiene latencia y puede
  fallar con overlays, Game Booster/Game Launcher de Samsung, pantalla
  partida o ventana flotante. Un falso negativo = el juego arranca sin
  aislar unos segundos; un falso positivo = aislamiento sin juego. El
  periodo de gracia y el antirrebote se ajustan con pruebas reales.
- **Flujos del propio juego fuera del juego**: login en navegador,
  Play Games/servicios de Google, pagos o anticheat pueden necesitar
  otra app con red. Por defecto solo el juego tiene conexión (lo
  aprobado); una lista de apps acompañantes explícita es una decisión
  nueva de Saw si CODM la necesita.
- **DNS**: las consultas del juego van por WireGuard al DNS de la config;
  las de las demás apps se descartan. Si la config no trae DNS, hay que
  decidir y documentar el comportamiento (sin DNS, el juego puede no
  resolver nada).
- **Notificaciones**: durante el aislamiento no llegan mensajes de otras
  apps. Es el comportamiento buscado, pero consta.
- **Batería/latencia**: sondeo UsageStats + filtrado por paquete +
  servicio permanente cuestan batería; se mide y se informa, no se
  promete «sin coste».
- **Un solo VPN activo**: armar/activar Turbo convive mal con otro túnel
  o otra app VPN; la máquina de estados debe definir qué pasa si Saw
  levanta un túnel normal con el Turbo armado (por defecto: el Turbo
  manda al detectar juego y restaura después; a confirmar en pruebas).

### 9.7 Puertas de verificación del lote 2 (antes de declarar nada)

1. Spike 9.4: paquetes filtrados entran/salen de wireguard-go con
   rendimiento aceptable.
2. Atribución UID fiable con el tráfico UDP real de CODM.
3. Prueba de fuga: con Turbo activo, otra app (navegador, mensajería)
   no tiene red y el juego sí, por la IP del túnel.
4. Salida del juego restaura la red sola; parada manual también.
5. Matar el proceso: comportamiento real documentado sin maquillar.
6. Latencia/batería en partida real en el S20 FE.

## 10. Función 3 — Latencia «Respuesta WG» (lote 2)

### Método aprobado y por qué

WireGuard descarta en silencio todo lo no autenticado: un UDP vacío o
basura al endpoint no recibe respuesta que cronometrar, ICMP no prueba
el puerto UDP de WireGuard (y muchos servidores lo bloquean), y medir
DNS o un TCP a otro puerto mediría otra cosa. El único método válido es
un **handshake WireGuard real**: enviar una iniciación Noise IK
construida con las claves del propio túnel y cronometrar la respuesta
autenticada del servidor (1 RTT). Se etiqueta siempre
**«Respuesta WG ≈ X ms»**, nunca «ping».

### Diseño

- Construir la iniciación según el protocolo (tipo 1: índice emisor,
  efímera, estática cifrada, timestamp TAI64N cifrado, MAC1/MAC2)
  reutilizando `Curve25519`/`KeyPair` del módulo `tunnel`, sin
  dependencias nuevas y sin tocar el motor. Incluir la `PresharedKey`
  en la derivación si la config la lleva; sin ella no habrá respuesta.
- Validar la respuesta (tipo 2: índice receptor coincidente con el
  emisor de la sonda, MACs) antes de dar el tiempo por bueno. Una
  respuesta cookie (tipo 3, servidor bajo carga) cuenta como respuesta
  del servicio a efectos de RTT o como estado propio, nunca como error
  genérico; decidir y documentar al implementar.
- Resolver el endpoint (DNS) **antes** y medir solo el handshake con
  reloj monótono (`nanoTime`), para no mezclar DNS con latencia. La
  resolución prefiere IPv4 en upstream (`InetEndpoint.getResolved()`);
  documentar qué familia se midió si el endpoint tiene ambas.
- Parámetros iniciales: timeout 1,5–2 s, 2 intentos quedándose con el
  mínimo, máximo ~3 sondas concurrentes (coroutines en IO), caché con
  TTL corto (~60 s) invalidada al cambiar de red, refresco al abrir la
  lista y manual. Nunca en bucle continuo (batería y ruido contra los
  servidores).
- UI en la lista de túneles junto a cada túnel (patrón de
  `ObservableTunnel`/`tunnel_list_item.xml`), con estados:
  sin medir · midiendo · «Respuesta WG ≈ X ms» (con antigüedad si es de
  caché) · sin respuesta · error de DNS · error de config · **activo**
  (ver abajo). Túneles con varios peers: medir cada peer; qué muestra
  la lista (único peer, mínimo o rango) y el detalle por peer queda
  pendiente de decidir al implementar, sin inventar un número único que
  oculte peers caídos.
- Sin registrar claves, timestamps ni payloads en logs; la sonda no
  guarda nada fuera de la caché en memoria.

### Riesgos que el diseño debe gestionar

- **Roaming de endpoint**: al autenticar la iniciación, el servidor
  actualiza el endpoint del peer a la IP:puerto de origen de la sonda.
  Por eso **no se sondea el túnel activo** (robaría el retorno a la
  sesión real hasta el siguiente handshake): en activo se muestra
  «Activo» y, si se quiere, la edad del último handshake
  (`Statistics.PeerStats.latestHandshakeEpochMillis`), nunca una
  latencia inventada. Sondear un túnel inactivo mueve su endpoint en el
  servidor hasta que el cliente real conecte (se autocorrige al
  conectar); si esa misma config se usa a la vez en otro dispositivo,
  la sonda le robaría el endpoint y puede tumbarle la sesión: avisar en
  la UI/documentación.
- **Anti-replay**: el timestamp TAI64N debe ser siempre creciente y la
  hora del teléfono correcta; si no, el servidor descarta en silencio y
  parecerá «sin respuesta». Una sonda con reloj adelantado puede además
  envenenar el anti-replay de la conexión real posterior.
- **Estado en el servidor**: cada sonda crea/renueva sesión en el
  servidor como si el cliente conectara; con límites de sesiones o
  rate-limiting puede haber efectos laterales. De ahí la caché y la
  prohibición de bucles.
- **«Sin respuesta» no prueba servidor caído**: firewall, NAT, UDP
  filtrado por la red, PSK errónea o reloj mal dan el mismo silencio.
  La UI lo dice así, sin diagnósticos inventados.

## 11. Compilación y entrega

- **GitHub Actions** es la vía de compilación y entrega: workflow
  `.github/workflows/build-apk.yml` (push a `personalizado` y manual),
  checkout con submódulos recursivos, JDK 17 Temurin, SDK con plataforma
  android-36, build-tools, CMake y **NDK con versión fijada**
  (27.2.12479018 en el workflow; debe coincidir con el `ndkVersion`
  fijado en Gradle, tarea del lote 1), caché de Gradle, y artefacto APK
  subido con tamaño, ABIs contenidas y SHA-256 en el registro.
- **Firma interina (lote 1)**: el tipo `release` firma con la llave
  debug (signingConfig debug en Gradle) y el workflow compila
  `assembleRelease`: instalable, minificado, paquete exacto
  `com.gennis.wgturbo`. No es la firma definitiva.
- **Firma**: con firma debug generada en el runner de Actions, cada
  ejecución puede firmar con una llave distinta (runner efímero): el
  APK nuevo **no instalará encima** del anterior sin desinstalar.
  Instalar encima entre versiones exige una **llave estable** guardada
  como secreto de Actions; esa llave es la identidad de la app y si se
  pierde tocará desinstalar. Saw aprobó la llave estable el 2026-12-13 y los 4 secretos quedaron creados y verificados en Actions el 2026-12-14; sin valores en el repo, chat ni Telegram. Token temporal por revocar tras crearlos.
- Cada entrega a Saw incluye: cambios, limitaciones conocidas, tamaño,
  arquitectura (arm64-v8a), enlace al artefacto de Actions, commit e
  instrucciones de instalación. Nada se entrega desde una compilación
  local.
- Verificación de artefacto mínima en CI: el APK solo contiene
  `lib/arm64-v8a/`, tamaño y SHA-256 registrados; paquete/versión/
  etiqueta se confirman con `aapt2 dump badging` en el registro.

## 12. Historial de decisiones

- 2026-12-13: Saw presenta el proyecto («solo lee») y autoriza buscar
  WireGuard y hacer fork si es necesario. Auditoría Fase 1 en solo
  lectura sobre `master` @ `e7b3a3c`: viabilidad de las cuatro funciones
  con los matices recogidos arriba; fork necesario (espejo sin permiso
  de escritura, sin fork previo) pero bloqueado esperando inicio de
  sesión de Saw en GitHub.
- 2026-12-13: Saw aclara que «cortafuegos» = kill switch, pregunta si la
  app puede ser cortafuegos y túnel a la vez, y **rechaza el lockdown
  manual**: exige Turbo automático (abrir CODM → solo el juego con
  conexión por WireGuard y demás apps desconectadas → al salir se
  restaura solo), con permisos una sola vez (VPN, acceso de uso, batería
  sin restricción). Aprueba paquete propio y aceptar `text/plain` al
  abrir `.conf` con validación y confirmación.
- 2026-12-13: identidad fijada — paquete `com.gennis.wgturbo`, etiqueta
  «WG Turbo», versión `1.0.20260315-turbo1` (520), arm64-v8a exclusivo,
  updater desactivado, sin servicios externos. Alcance por lotes:
  lote 1 identidad/updater/abiFilters/workflow/función 1; lote 2 Turbo
  + latencia. Firma debug de momento, llave estable pendiente.

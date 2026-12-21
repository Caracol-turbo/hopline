[English](README.md)

<p align="center"><img src="docs/banner@2x.png" width="720" alt="Hopline"></p>

# Hopline

> Juega con tus amigos en tu mundo de un jugador con un solo clic. Sin cuentas, sin reenvío de puertos, sin nube.

[Discord](https://discord.gg/bYCJXYBxtj) · [Ko-fi](https://ko-fi.com/lxgnzlz05) · [Avisar de un fallo](https://github.com/Gnevoo/hopline/issues)

## Cómo funciona (jugadores)

1. El anfitrión abre su mundo de un jugador y pulsa **Esc → «Invitar amigos»** (o escribe `/hopline invite`). El mod copia un código de invitación que empieza por `hop1:`.
2. El amigo abre **Multijugador → Conexión directa** (o **Añadir servidor**), pega el código y se une.
3. El mundo solo es accesible mientras el anfitrión está jugando.

El código de invitación aparece oculto (como asteriscos) en las cajas de texto.

## Métodos de conexión

Hopline los prueba automáticamente, del más rápido al más lento:

| # | Método | Cómo conecta |
|---|---|---|
| 1 | **Misma red (LAN)** | Conexión directa cuando el anfitrión y el amigo están en la misma red local. |
| 2 | **Redirección de puertos del router (UPnP)** | Abre un puerto en el router del anfitrión; también abre los puertos UDP del chat de voz (Simple Voice Chat, Plasmo Voice). |
| 3 | **Peer-to-peer directo** | UDP hole punching (STUN) con transporte fiable KCP y SecureChannel cifrado de extremo a extremo. |
| 4 | **Relay cifrado como alternativa** | Relés compatibles con iroh, que se usan cuando no se abre ninguna ruta directa. |

Las solicitudes de unión viajan por el relay y por ntfy.sh; no hace falta ninguna cuenta ni ningún servidor nuestro.

## Relays

Integrados están los cuatro relays públicos de n0 (Europa, EE. UU. Este, EE. UU. Oeste, Asia-Pacífico) y los relays propios de PermaLAN en Heroku, en Europa y EE. UU. (siempre activos); se usa el que responde más rápido. Los relays de Heroku necesitan un token de acceso que viene dentro de Hopline; cualquiera puede leerlo en el código (solo evita el abuso casual). `hopline.relays` y `hopline.relay.token` siguen sirviendo para usar tu propio relay; tu token solo se envía a los relays que indiques.

El relay de Europa lo dona [Jesús Rodríguez (@Jelosus2)](https://github.com/Jelosus2). ¡Gracias!

## Características

- **Chat de voz**: Simple Voice Chat y Plasmo Voice funcionan en todas las rutas (LAN, Tailscale, UPnP, P2P directo y relay; Steam con el complemento Hopline Steam). La verificación dentro del juego en cada ruta está en curso durante las compilaciones de desarrollo de la 1.1.0.
- **Rutas adicionales**: otros mods pueden añadir formas de conectar (Transport API); la primera: Hopline Steam.
- **Estado en la lista de servidores**: las invitaciones guardadas muestran si el anfitrión está en línea, con el ping real.
- **`/ping` en directo**: los comandos `/ping`, `/ping <jugador>` y `/ping all` miden el tiempo de ida y vuelta real.
- **Avisos de conflictos entre mods**: avisa de mods que entran en conflicto con alojar en LAN (por ejemplo, otros mods de LAN o de túneles).
- **Amigos no premium**: pueden entrar y cada nombre conserva su identidad (y su inventario), aunque el mundo pase de modo online a offline y al revés.
- **Skins**: `/skin <nombre>`, `/skin url <enlace https> [slim|classic]` y `/skin reset`; las skins premium se cargan automáticamente.
- **Contraseñas opcionales**: desactivadas en Hopline por sí solo; el anfitrión activa las contraseñas de jugador desde los ajustes de mundo de PermaLAN.
- **Fabric y NeoForge**.

## Versiones compatibles

| Minecraft | Fabric | NeoForge |
|---|---|---|
| 1.20.1 | Sí | — |
| 1.21.1 | Sí | Sí |
| 1.21.11 | Sí | Sí |
| 26.1.2 | Sí | Sí |
| 26.2 | Sí | Sí |
| 26.3 | Sí | Sí |
| 26.4.1 | Sí | — |

- **Requisitos**: Fabric API y Fabric Language Kotlin en Fabric; Kotlin for Forge en NeoForge.
- **Solo en el cliente**: solo lo necesitan los jugadores; funciona con el servidor integrado de vanilla.

## Privacidad y seguridad

- **Un código de invitación permite a cualquiera que lo tenga intentar unirse** mientras alojas el mundo: compártelo solo con amigos.
- **El tráfico va cifrado de extremo a extremo.**
- **Los relays públicos y ntfy solo ven datos cifrados.**
- **Sin telemetría.**

Hopline comprueba una vez al día si existe una versión nueva: pregunta a GitHub Releases por la última versión del repositorio de Hopline (y de los mods construidos sobre Hopline, como PermaLAN) y no envía nada más que esa petición, con un User-Agent `Hopline/<versión>`. La respuesta se guarda en caché durante 24 horas en `<gameDir>/hopline/update-check.json`. Puedes desactivar la comprobación con la propiedad de sistema `-Dhopline.updateCheck=false` o con el ajuste "Buscar actualizaciones".

## Hopline y PermaLAN

[PermaLAN](https://github.com/Gnevoo/permalan) se construye sobre Hopline para hacer los mundos permanentes: el mundo se guarda en la nube de los propios jugadores y lo aloja quien esté jugando. PermaLAN necesita Hopline como mod aparte (igual que el mod de Kotlin), así que los jugadores de PermaLAN instalan los dos. Usa Hopline por separado cuando solo quieras jugar juntos mientras el anfitrión está en línea.

## Para desarrolladores

Compila con **JDK 25**: `./gradlew build` (todas las versiones) o `./gradlew :1.21.1-fabric:build` (una sola). La compatibilidad multiversión la aporta Stonecutter (ver [DECISIONS.md](DECISIONS.md)).

Artefactos Maven: `./gradlew publishToMavenLocal` publica `dev.hopline:hopline-<loader>-<mc>:<version>` (por ejemplo `dev.hopline:hopline-fabric-1.21.1:1.0.0`). Los mods pueden compilar contra él y declararlo como dependencia obligatoria.

API pública: los mods construidos sobre Hopline compilan contra la lista de [PUBLIC_API.md](PUBLIC_API.md); esos nombres siguen versionado semántico y todo lo demás en los jars de Hopline es interno.

Propiedades de sistema para desarrolladores:

| Propiedad (ejemplo) | Efecto |
|---|---|
| `-Dhopline.transports=upnp,p2p` | Un invitado solo prueba estos tipos de transporte. |
| `-Dhopline.host.transports=p2p` | Un anfitrión solo publica estos tipos de transporte. |
| `-Dhopline.ntfy.base=<url>` | Usa tu propio servidor ntfy para la señalización P2P. |
| `-Dhopline.relays=<url,url\|off>` | Usa tus propios relays iroh (separados por comas); `off` desactiva el relay. |
| `-Dhopline.relay.token=<token>` | Token de acceso para los relays indicados en `hopline.relays` (solo se envía a ellos). |
| `-Dhopline.p2p.relayOnly=true` | Un jugador que se une se salta todas las rutas directas y juega a través del relay (para pruebas). |

Los nombres antiguos de PermaLAN 1.2.x (`-Dpermalan.transports`, `-Dpermalan.host.transports`, `-Dpermalan.ntfy.base`) se siguen aceptando cuando la propiedad `hopline.*` correspondiente no está definida, con un aviso de obsolescencia.

Las pruebas en vivo de los relays se ejecutan con la variable de entorno `HOPLINE_LIVE_RELAY=1` (opcional `HOPLINE_LIVE_RELAY_URL`).

## Créditos

- **Protocolo de relay de iroh** — n0, inc. (MIT/Apache-2.0)
- **Referencia de BLAKE3** (CC0/Apache-2.0)
- **Ideas de P2PClient** — Tyuanfang

Consulta [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) para ver las licencias completas.

## Apoyo

Hopline es gratuito y de código abierto. Si te ahorra pagar un servidor, puedes apoyarlo en [Ko-fi](https://ko-fi.com/lxgnzlz05). Ayuda, novedades y versiones beta en [Discord](https://discord.gg/bYCJXYBxtj).

## Licencia

MIT © Gnevoo (ver [LICENSE](LICENSE)).

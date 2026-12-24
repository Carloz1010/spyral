# Spyral para Android: diseño

Fecha: 2026-12-20. Basado en una app de prueba (fuera del repositorio), probada en un Xiaomi 22101320G con Android 14 y Spotify 9.2.10.

## Para qué
Llevar Spyral al teléfono lo más parecida posible a la del PC: dejar sonar una estación (una playlist de Spotify) que avanza sola como una radio real, cambiarla sin abrir la app y guardar en Me gusta lo que suena. Es para uso personal y para unos pocos amigos, cada uno con su propia app del panel de Spotify.

## Metas
- La radio funciona igual que en el PC: las estaciones avanzan con el reloj aunque no se escuchen, se entra en la canción y el segundo donde iría la estación, nunca suenan dos canciones a la vez y no hay pausa, adelantar ni saltar dentro de Spyral.
- Se controla desde una barra lateral que flota sobre cualquier app, sin abrir Spyral.
- Tiene una pantalla principal con el diseño «Estela», un editor de estaciones y Configuración, como el PC.

## No metas (primera versión)
- Volumen dentro de Spyral: se usan los botones del teléfono.
- Abrir sola al encender el teléfono, porque Android 14 lo restringe.
- Compartir código con la app del PC.
- Publicarla en Google Play. Se reparte como APK en las Releases de GitHub.

## Anti-metas (sería un fracaso aunque funcione)
- Tocar el volumen general del teléfono. El usuario lo rechazó: baja lo que la persona esté haciendo.
- Dos notificaciones visibles o botones en los ajustes rápidos. El usuario rechazó las dos cosas.
- Que la barra estorbe: debe ser mínima y no robar toques fuera de su zona.

## Formas consideradas
1. **App propia de Android en Kotlin** (elegida por el usuario). Todo lo que corre en segundo plano (radio, barra, reconexión) queda en un solo lugar, y las pantallas quedan hechas para el dedo. A cambio, las pantallas se dibujan de nuevo y no se reutiliza la interfaz del PC.
2. **Tauri para Android**, reutilizando React. Se descartó: la parte de segundo plano igual tendría que ir en Kotlin, la interfaz de Tauri muere al cerrar la app (y en el teléfono Spyral vive casi siempre cerrada) y casi todo el código del PC es propio de Windows.
3. **Kotlin con la interfaz React en un WebView.** Se descartó: necesita una capa que imite a Tauri y añade un puente frágil para pantallas que en el teléfono son secundarias.

## Lo que decidió el usuario
- **Controles: una barra lateral** como la de los juegos de Xiaomi. Es una rayita roja en el borde derecho que se mueve arrastrándola hacia arriba o abajo y recuerda su lugar. Al arrastrarla hacia dentro, o al tocarla, sale un menú.
- **Menú con portadas, como la franja del PC.** Las portadas de las estaciones se deslizan y la elegida crece (240 ms; sin animación si Android tiene «reducir animaciones»). Se recorre con ‹ › o deslizando el dedo sobre las portadas, y también se puede tocar una. Muestra el nombre de la estación con «Sonando», «Sintonizando…» o «Apagada», la canción con su portada, el artista, el corazón de Me gusta (vacío o relleno) y el logo oficial de Spotify (blanco, completo, mínimo 70 px). Abajo hay una fila con **⏻ Apagar**, **↻ Actualizar** y **✕ Salir**. Se cierra solo a los 4 s o al tocar fuera.
- **Sonar mientras recorres:** al quedarse unos 0,4 s en una estación, esa suena; pasar rápido no carga cada una. Se puede desactivar en Configuración, como en el PC.
- **Transición (4c):** Spyral pide a Android un foco de audio breve tipo «navegación» (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), y Android baja suavemente solo a Spotify. Luego pausa → salta a la canción → pausa → va al segundo → continúa → devuelve el foco y Spotify sube. Tarda unos 2–3 s y no toca el volumen del teléfono.
- **Quitar la barra (2026-12-24):** al arrastrarla aparece una X abajo; al soltarla ahí la barra se va y la música sigue (con la radio apagada, Spyral se cierra). Vuelve al abrir Spyral.
- **Sin notificación propia (2026-12-24):** Spyral no pide permiso de notificaciones. El servicio sigue teniendo una mínima, que desde Android 13 no se ve. Quedan la de reproducción de Spotify y el aviso de Android por la barra. La conexión con Spotify se suelta a mitad de canción porque, mientras dura, Spotify muestra otra vacía.

## Cómo funciona por dentro (comprobado en la prueba)
- **Conexión:** Spotify App Remote 0.8.0 y Spotify Auth 2.1.0, los archivos oficiales de las Releases de `github.com/spotify/android-sdk`, guardados en `android/app/libs/`. Android 14 bloquea la pantalla de permiso que abre App Remote, así que primero se pide el permiso con Auth desde una pantalla de Spyral y después se conecta. Requiere la app de Spotify instalada y Premium (`canPlayOnDemand`).
- **Leer una estación:** `ContentApi.getChildrenOfItem` sobre la playlist da todas sus canciones, sin límite de 80 y **sin cortar la música**, pero sin duración. Las duraciones salen de la API web oficial (`GET /v1/tracks?ids=`, 50 por pregunta) con el permiso de Auth. Spotify respondió 429 `QUOTA_EXCEEDED` tras unas 5 lecturas completas en minutos, así que se guardan en el teléfono y se comparan una vez al día. Ante un 429 se espera lo que pide Spotify, igual que en el PC. **Decidido con el usuario (2026-12-21):** mientras Spotify no dé una duración, se usa una estimada de 3:30 y se corrige cuando la canción suena. Las estaciones con estimadas se vuelven a comparar cada 6 h. La espera de un 429 se guarda en el teléfono y vale aunque se reinicie la app.
- **Entrar en una canción:** `play(canción)` (la canción sola, no dentro de la playlist) y luego `seekTo`; arranca en unos 0,1 s. **Por qué sola (2026-12-21):** dentro de las playlists de Spotify, su «Automix» recorta el final de cada canción y App Remote da la duración recortada (de 5 a 19 s menos, medido contra la página pública de cada canción), así que Spyral cortaba las canciones antes. Tocada sola, la canción suena y se informa completa aunque Automix esté encendido. Por lo mismo, Spotify queda con repetir y aleatorio apagados: si un salto llega tarde, Spotify pasa a otra canción y Spyral lo corrige.
- **Me gusta:** `UserApi.getLibraryState` y `addToLibrary`, sin otro inicio de sesión. Nunca se quita una canción de Me gusta.
- **Portadas de las estaciones:** oEmbed público, como en el PC. Portada de la canción: `ImagesApi`.
- **No funciona:** `ConnectApi.connectSetVolume` responde «No IAP endpoint».
- **Segundo plano:** la barra es una ventana `TYPE_APPLICATION_OVERLAY` (permiso «Mostrar sobre otras apps») dentro de un servicio en primer plano de tipo `mediaPlayback`. Con notificación aguantó al cerrar la app desde recientes y estuvo más de 30 min conectada. Sin notificación, Xiaomi la mató. En la fase 1, sin la barra, Xiaomi cerró Spyral al quitarla de recientes aunque tenía la notificación: hay que volver a probarlo en la fase 2. Tras unos 22 min en pausa, Spotify corta la conexión; Spyral la recupera sola en segundos. Sin internet muestra «Sin internet» y reintenta sola.
- **Reconexión:** tras unos 17 min en pausa, Spotify cortó la conexión y la prueba no supo volver. La app real reconecta sola sin pantalla y, si eso falla, el menú lo dice.

## Reglas del PC que se mantienen
- Al abrir la app suena sola la última estación; la primera vez abre apagada.
- Cada estación arranca en una canción y un segundo al azar cada vez que se abre la app. Las siguientes suenan desde el inicio, en orden aleatorio, y la playlist se repite siempre.
- Las estaciones, los nombres y las canciones se guardan en el teléfono para abrir rápido. Las 11 oficiales salen del `stations.json` del repositorio, copiado al construir. El editor agrega pegando un enlace, cambia el orden y quita (mínimo 1, máximo 40), y tiene «Volver a las originales».
- El nombre y la imagen de cada estación son los de su playlist. Nada encima de las imágenes ni recortes.
- Fallos que siempre se manejan: Spotify no instalado, sin Premium, permiso rechazado, sin internet, conexión perdida y 429. Un 429 o no tener internet nunca se muestra como «Sin conectar».

## Pantallas
- **Principal («Estela» vertical):** barra propia con logo y Beta; portada grande, canción, artista, corazón, logo de Spotify y una barra fina de avance (solo para ver); «Encender · última estación» cuando está apagada; la cuadrícula de portadas de estaciones. Al mantener el dedo sobre una portada se ve qué suena ahí, sin tapar las portadas. Hay una espiral tenue de fondo, nunca encima de imágenes. Su aspecto exacto se decide con maquetas antes de construirla (fase 3).
  - **Elegida (21-12-2026): la maqueta B, «como el PC».** De arriba abajo: barra propia (logo de Spyral, «Spyral», Beta, engranaje); portada de la canción a la izquierda (unos 120 dp) y al lado «Sonando · estación» en rojo con la mini espiral que gira, la canción (Barlow Condensed, grande) y el artista; debajo, corazón y logo de Spotify; la barra fina de avance; luego «Estaciones» y la cuadrícula de 4 columnas con todas las estaciones a la vista (nombre debajo de cada portada, la que suena con marco rojo). Apagada: logo de Spyral en lugar de la portada, «Radio apagada» y el botón «Encender · última estación». Al mantener el dedo sobre una portada, junto a «Estaciones» se ve qué suena ahí (portada, canción, artista, logo de Spotify). Abajo, «Apagar» y «Actualizar» como en el menú de la barra. Los avisos (sin internet, reconectando) van bajo la canción, sin taparla.
  - Mientras no exista la Configuración de la fase 4, el engranaje abre una vista sencilla con lo de la pantalla de prueba (Client ID, permiso, «Mostrar sobre otras apps», «Sonar mientras recorres», «Salir»). «Editar» aparece en la fase 4.
- **Editor de estaciones:** el mismo que el del PC, con ↑ ↓ para ordenar.
- **Configuración:** «Sonar mientras recorres», lado de la barra, cuenta de Spotify (Client ID y volver a pedir permiso), «Salir de Spyral» y la versión.
- **Bienvenida (la primera vez, o si falta algo):** pegar el Client ID; Spyral muestra el nombre del paquete y la huella SHA-1 para copiarlos al panel de Spotify, junto con la dirección de regreso `spyral://callback`. Luego pide el permiso de Spotify, «Mostrar sobre otras apps» y las notificaciones. En Xiaomi recomienda «Sin restricciones» de batería. Termina con «Comprobar».

## Lo que falta por resolver (al empezar la fase 1)
- **Orden aleatorio y fin de canción.** Al terminar una canción, Spotify pasa a la siguiente de la playlist, no a la del orden aleatorio de Spyral. Hay que medir dos formas y quedarse con la que no deje oír un pedazo de la canción equivocada: (a) dejar que Spotify cambie y saltar de inmediato, con foco de audio, a la siguiente de Spyral; o (b) reproducir cada canción sola con repetir una y saltar a la siguiente al detectar que se repite, como hace el PC con Soloist. Si ninguna queda limpia, se pregunta al usuario antes de cambiar la regla.
  - **Resultado (fase 1, 2026-12-21):** se usa una variante de (a): Spyral salta a la siguiente de su orden 0,5 s antes de que termine la canción según la posición de Spotify (más el «Fundido» si está activado), **sin bajar el volumen** y preguntando antes a Spotify su posición real: el usuario notó que bajarlo cortaba el final «como si hubiera una transición». Solo se baja si Spotify ya pasó por su cuenta a una canción que no es la de la estación. Queda un pedacito de medio segundo, con el volumen bajo, al sintonizar: Spotify empieza la canción nueva desde 0:00 antes de ir al segundo elegido.

- **Permiso de internet de larga duración.** El permiso de Auth tipo `TOKEN` dura 60 min y se pide con una pantalla. Por eso la comparación diaria se hace cuando la persona abre Spyral; si no la abre, se hace la próxima vez. Si hace falta que corra con la app cerrada, se evalúa usar `CODE` con PKCE y guardar el permiso en el almacén seguro de Android, igual que el refresh token del PC.

## Lo que queda al criterio de quien construye
Nombres de clases y archivos, cómo se guardan los datos en el teléfono (archivos JSON en la carpeta privada de la app, como `%APPDATA%` en el PC), las pruebas unitarias del reloj (las mismas del `clock.rs` del PC, pasadas a Kotlin) y el estilo interno del código. Interfaz en español; código y commits en inglés.

## Para comunicar a quien use Spyral en Android
Avisos que deben ir en la guía, el README o la ayuda cuando se reparta la versión de Android:
- **La música sale de Spotify, no de Spyral.** Spyral es como un control remoto: le dice a Spotify qué canción y desde qué segundo. Por eso Spotify tiene que estar instalado, con sesión iniciada y Premium.
- **Cerrar Spotify corta la música.** Si se quita Spotify de recientes mientras suena una estación, la música se detiene (lo hace Spotify o el teléfono, y Android no deja que otra app lo impida). Spyral lo nota y en unos 6 s vuelve a sintonizar la estación sola, en la canción y el segundo donde iría (comprobado en un Xiaomi el 21-12-2026). Si antes se había pausado, se queda apagada.
- **Para que no pase por accidente:** fijar Spotify en recientes. En Xiaomi: abrir recientes, mantener presionada (o bajar) la tarjeta de Spotify y tocar el candado; así «Limpiar todo» no lo cierra. Falta comprobar si también evita que se cierre al deslizar solo esa tarjeta.
- **Cerrar Spyral no corta la música:** la barra y la radio siguen vivas en segundo plano (comprobado en Xiaomi). Para apagar del todo, «Salir».
- **Permiso «Mostrar sobre otras apps»:** sin él no aparece la barra lateral; la app lo pide con un botón.

## Fases
1. **Motor:** proyecto `android/`, conexión y permiso, estaciones con caché diaria, reloj, transición 4c, fin de canción, servicio con notificación mínima y reconexión. Se prueba con una pantalla sencilla.
2. **Barra y menú con portadas:** sonar mientras recorres, Me gusta, ⏻ y ↻. Hecha el 21-12-2026 (rama `android-phase2`): la barra es parte de Spyral (mismo motor y estaciones que la pantalla), se actualiza con cada cambio aunque el menú esté cerrado, guarda las portadas de las estaciones en el teléfono (oEmbed, una vez al día) y pide la de cada canción apenas empieza. Las portadas de los lados se acomodan al ancho y nunca se recortan; con un aviso (sin internet) la canción que suena sigue visible y el aviso va junto a la estación. Si Spotify se detiene solo al final de una canción (Autoplay apagado y el salto llegó tarde), Spyral pasa a la siguiente en vez de apagarse. El símbolo ⏻ no existe en Barlow: va dibujado. Ajustes del usuario tras probarla: el menú se cierra solo a los 8 s sin tocarlo, una estación suena tras quedarse 0,6 s en ella (en el PC son 0,4 s), el menú no cambia de tamaño mientras carga una estación y se oculta con un fundido corto. Si se cierra Spotify mientras suena (quitándolo de recientes), la música se corta porque el sonido sale de Spotify; al reconectar, Spyral vuelve a sintonizar la estación sola (elegido por el usuario). Si antes se había pausado, sigue apagada.
3. **Pantalla principal Estela:** primero maquetas para elegir. Hecha el 21-12-2026 (rama `android-phase3`) con la maqueta B: la canción con su portada al lado, la cuadrícula de 4 con todas las estaciones, la vista previa al mantener el dedo y «Encender · última estación». Las canciones guardadas recuerdan su portada (se completa con la próxima lectura de cada estación); mientras no la tienen, la vista previa muestra la portada de la estación. La barra y la pantalla comparten las portadas de las estaciones. La app es siempre oscura, también detrás de las barras de Android. Si falta el Client ID abre directo en la configuración provisional. Al encender, Spotify recién despierto rechaza las primeras canciones unos segundos: eso ya no marca la estación como «No disponible» (solo cuenta cuando Spotify ya tocó una canción desde que se conectó).
4. **Editor, Configuración y bienvenida.** Hecha el 21-12-2026 (rama `android-phase4`). «Editar» junto a «Estaciones» abre el editor del PC (pegar enlace, Cambiar, Quitar, ↑ ↓, «Guardar cambios», «Volver a las originales»); el nombre de una playlist nueva sale de oEmbed. Al guardar no se corta la música si la estación que suena sigue en la lista; si se quitó, baja y se apaga. Configuración tiene el lado de la barra (derecha o izquierda: el menú sale de ese lado). La bienvenida aparece la primera vez, si falta el Client ID o «Mostrar sobre otras apps», o si Spotify rechaza el permiso (sin internet no aparece); muestra el paquete, la huella SHA-1 y `spyral://callback` para copiarlos, y en Xiaomi recomienda «Sin restricciones» de batería (Android no deja comprobarlo, así que siempre se ve como consejo).
5. **Reparto:** llave de firma propia (fuera del repositorio), APK en Releases, README, `src-tauri/terms.txt` actualizado y CLAUDE.md.

Cada fase termina cuando pasan `gradlew testDebugUnitTest`, `gradlew lintDebug` y `gradlew assembleDebug` y se probó en el teléfono.

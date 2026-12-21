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
- **Menú con portadas, como la franja del PC.** Las portadas de las estaciones se deslizan y la elegida crece (240 ms; sin animación si Android tiene «reducir animaciones»). Se recorre con ‹ › o deslizando el dedo sobre las portadas, y también se puede tocar una. Muestra el nombre de la estación con «Sonando», «Sintonizando…» o «Apagada», la canción con su portada, el artista, el corazón de Me gusta (vacío o relleno) y el logo oficial de Spotify (blanco, completo, mínimo 70 px). Abajo hay una fila con **⏻ Apagar** y **↻ Actualizar**. Se cierra solo a los 4 s o al tocar fuera.
- **Sonar mientras recorres:** al quedarse unos 0,4 s en una estación, esa suena; pasar rápido no carga cada una. Se puede desactivar en Configuración, como en el PC.
- **Transición (4c):** Spyral pide a Android un foco de audio breve tipo «navegación» (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`), y Android baja suavemente solo a Spotify. Luego pausa → salta a la canción → pausa → va al segundo → continúa → devuelve el foco y Spotify sube. Tarda unos 2–3 s y no toca el volumen del teléfono.
- **Notificación mínima:** Android cierra la barra sin una. Es silenciosa, de importancia mínima, sin ícono arriba ni botones, y solo dice «Spyral».

## Cómo funciona por dentro (comprobado en la prueba)
- **Conexión:** Spotify App Remote 0.8.0 y Spotify Auth 2.1.0, los archivos oficiales de las Releases de `github.com/spotify/android-sdk`, guardados en `android/app/libs/`. Android 14 bloquea la pantalla de permiso que abre App Remote, así que primero se pide el permiso con Auth desde una pantalla de Spyral y después se conecta. Requiere la app de Spotify instalada y Premium (`canPlayOnDemand`).
- **Leer una estación:** `ContentApi.getChildrenOfItem` sobre la playlist da todas sus canciones, sin límite de 80 y **sin cortar la música**, pero sin duración. Las duraciones salen de la API web oficial (`GET /v1/tracks?ids=`, 50 por pregunta) con el permiso de Auth. Spotify respondió 429 `QUOTA_EXCEEDED` tras unas 5 lecturas completas en minutos, así que se guardan en el teléfono y se comparan una vez al día. Ante un 429 se espera lo que pide Spotify, igual que en el PC. **Decidido con el usuario (2026-12-21):** mientras Spotify no dé una duración, se usa una estimada de 3:30 y se corrige cuando la canción suena. Las estaciones con estimadas se vuelven a comparar cada 6 h. La espera de un 429 se guarda en el teléfono y vale aunque se reinicie la app.
- **Entrar en una canción:** `skipToIndex(playlist, n)` y luego `seekTo`. Acertó 5 de 5 veces y tarda entre 0,06 y 1,6 s.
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
- **Editor de estaciones:** el mismo que el del PC, con ↑ ↓ para ordenar.
- **Configuración:** «Sonar mientras recorres», lado de la barra, cuenta de Spotify (Client ID y volver a pedir permiso), «Salir de Spyral» y la versión.
- **Bienvenida (la primera vez, o si falta algo):** pegar el Client ID; Spyral muestra el nombre del paquete y la huella SHA-1 para copiarlos al panel de Spotify, junto con la dirección de regreso `spyral://callback`. Luego pide el permiso de Spotify, «Mostrar sobre otras apps» y las notificaciones. En Xiaomi recomienda «Sin restricciones» de batería. Termina con «Comprobar».

## Lo que falta por resolver (al empezar la fase 1)
- **Orden aleatorio y fin de canción.** Al terminar una canción, Spotify pasa a la siguiente de la playlist, no a la del orden aleatorio de Spyral. Hay que medir dos formas y quedarse con la que no deje oír un pedazo de la canción equivocada: (a) dejar que Spotify cambie y saltar de inmediato, con foco de audio, a la siguiente de Spyral; o (b) reproducir cada canción sola con repetir una y saltar a la siguiente al detectar que se repite, como hace el PC con Soloist. Si ninguna queda limpia, se pregunta al usuario antes de cambiar la regla.
  - **Resultado (fase 1, 2026-12-21):** se usa una variante de (a): Spyral salta a la siguiente de su orden 0,4 s antes de que termine la canción (más el «Fundido» de Spotify si está activado), con foco de audio. En el teléfono los finales de canción quedaron limpios. Queda un pedacito de medio segundo, con el volumen bajo, al sintonizar: Spotify empieza la canción nueva desde 0:00 antes de ir al segundo elegido.

- **Permiso de internet de larga duración.** El permiso de Auth tipo `TOKEN` dura 60 min y se pide con una pantalla. Por eso la comparación diaria se hace cuando la persona abre Spyral; si no la abre, se hace la próxima vez. Si hace falta que corra con la app cerrada, se evalúa usar `CODE` con PKCE y guardar el permiso en el almacén seguro de Android, igual que el refresh token del PC.

## Lo que queda al criterio de quien construye
Nombres de clases y archivos, cómo se guardan los datos en el teléfono (archivos JSON en la carpeta privada de la app, como `%APPDATA%` en el PC), las pruebas unitarias del reloj (las mismas del `clock.rs` del PC, pasadas a Kotlin) y el estilo interno del código. Interfaz en español; código y commits en inglés.

## Fases
1. **Motor:** proyecto `android/`, conexión y permiso, estaciones con caché diaria, reloj, transición 4c, fin de canción, servicio con notificación mínima y reconexión. Se prueba con una pantalla sencilla.
2. **Barra y menú con portadas:** sonar mientras recorres, Me gusta, ⏻ y ↻.
3. **Pantalla principal Estela:** primero maquetas para elegir.
4. **Editor, Configuración y bienvenida.**
5. **Reparto:** llave de firma propia (fuera del repositorio), APK en Releases, README, `src-tauri/terms.txt` actualizado y CLAUDE.md.

Cada fase termina cuando pasan `gradlew testDebugUnitTest`, `gradlew lintDebug` y `gradlew assembleDebug` y se probó en el teléfono.

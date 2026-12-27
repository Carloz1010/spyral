# Spyral: radio de escritorio con Spotify
App personal para Windows y Android: en Windows, mantener una tecla abre un selector de estaciones; en Android, una barra lateral. Cada estación es una playlist de Spotify.

## Marca
- Nombre: **Spyral** (se pronuncia "spiral"). Idea: descubrir canciones por casualidad dejando sonar una estación, fuera de lo que siempre recomienda el algoritmo.
- Paleta "Pulso": rojo `#FF3B5C`, blanco `#FFFFFF`, grafito `#16161A`, gris `#3A3A44`.
- Fuentes: Bahnschrift angosta (viene con Windows) para nombres de estaciones y canciones, en la franja y en la ventana; Barlow (licencia OFL, archivos y licencia en `src/assets/fonts/`) para todo lo demás; las letras de las teclas dibujadas en la franja van en Segoe UI porque la Q de Barlow parece un 0. Atajos de la franja en una fila centrada al pie (volumen, A, R, Q separados por rayitas), en minúsculas normales, con teclas grises con relieve.
- Logo: espiral doble blanca sobre círculo rojo, en `branding/` (el SVG y el programa que lo dibuja). Los íconos de `src-tauri/icons` se generan desde ese SVG con `npx tauri icon`.

## Stack (no cambiar ni añadir dependencias sin aprobación)
- Tauri 2 (con su función `tray-icon` para el ícono junto al reloj). Rust: tecla global, proceso de Soloist, lógica de radio. React + TypeScript + Vite: solo interfaz.
- Audio: Spotify Soloist, controlado por su WebSocket local. No usar Web Playback SDK ni librerías no oficiales.
- Me gusta: API web oficial de Spotify (PKCE, sin client secret), llamada desde la interfaz con `fetch`; Rust solo recibe la respuesta en 127.0.0.1, abre el navegador y guarda el permiso. Cada persona usa su propia app del panel de Spotify (nivel Personal: dueño con Premium + 5 personas).
- Si Spotify responde 429 (demasiadas preguntas), Spyral espera lo que pide antes de volver a preguntar, recuerda unos minutos si cada canción está en Me gusta y pide las portadas una vez al día aunque se reinicie. Un 429 o no tener internet nunca se muestra como «Sin conectar».
- Versión instalada de Soloist: 2.0.0.24. **Caduca el 11 de marzo de 2027**; descargar la nueva antes y actualizar esta línea.
- Librerías de Rust aprobadas: `tungstenite`, `keyring`, `rand`, `serde`, `serde_json`, `windows-sys` (solo para el teclado).
- Documentación: https://developer.spotify.com/documentation/soloist. Consultarla antes de usar un comando; no inventar.

## Android (carpeta `android/`, diseño en `docs/superpowers/specs/2026-12-20-android-design.md`)
- Kotlin nativo, sin Tauri. Audio y Me gusta: Spotify App Remote 0.8.0 y Spotify Auth 2.1.0 (archivos `.aar` oficiales de las Releases de github.com/spotify/android-sdk, en `android/app/libs/`). Duraciones de canciones: API web oficial (`/v1/tracks`). Documentación: https://developer.spotify.com/documentation/android.
- Librerías aprobadas: el kit de Spotify, Gson, androidx core, appcompat, activity y browser. Ninguna otra sin aprobación.
- Controles: una barra lateral (rayita roja en el borde que se arrastra para abrir un menú con portadas). Nunca botones en los ajustes rápidos ni notificaciones propias: Spyral no pide ese permiso (desde Android 13 la del servicio no se ve; en Android 12 o anterior sale mínima). Quedan solo la de reproducción de Spotify y el aviso de Android por la barra, elegido por el usuario.
- La barra se quita arrastrándola a una X que aparece abajo (la música sigue y vuelve al abrir Spyral; con la radio apagada, cierra Spyral). El menú de la barra tiene «Salir», que apaga la radio y cierra todo.
- Spotify muestra una segunda notificación vacía mientras dura la conexión de App Remote. Por eso Spyral la suelta a mitad de canción si nadie mira Spyral ni el menú (`needsLink`) y vuelve 8 s antes del final; las pausas y llamadas se notan con `AudioPlaybackCallback`. El aviso «se muestra sobre otras apps» es de Android y no se puede quitar mientras la barra se vea. No pedir al usuario que apague notificaciones en los ajustes: no le gustó.
- Transición: pedir a Android un foco de audio breve para bajar solo a Spotify → pausa → saltar → pausa → ir al segundo → continuar → devolver el foco. Nunca tocar el volumen general del teléfono. Sin volumen dentro de Spyral.
- Una tarea de Android termina cuando pasan `gradlew testDebugUnitTest`, `gradlew lintDebug` y `gradlew assembleDebug` (con `JAVA_HOME` en el jbr de Android Studio) y se probó en el teléfono.
- Reparto en Android: APK firmado con la llave propia del usuario (`%USERPROFILE%\.spyral\spyral-release.jks`, alias `spyral`). Su ruta y contraseña van en `%USERPROFILE%\.gradle\gradle.properties` (`spyralStoreFile`, `spyralStorePassword`; la ruta con `/`, porque Gradle toma `\` como escape), nunca en el repositorio ni en el chat. R8 va desactivado (`optimization { enable = false }`): con él la copia firmada se cerraba al abrir. Perder la llave obliga a todos a desinstalar para actualizar: el usuario guarda una copia. `gradlew assembleRelease` crea `app-release.apk`; va en las Releases de GitHub con la etiqueta `android-vX.Y.Z`, subiendo `versionCode` y `versionName` cada vez.
- El acuerdo (`src-tauri/terms.txt`) se copia a la app al construir. Spyral lo muestra la primera vez y otra vez cuando cambia su fecha «Última actualización»; nada se conecta a Spotify antes de «Acepto».

## Reglas de producto
- Sin pausa, adelantar, atrasar ni saltar canción: solo cambiar de estación o apagar la radio.
- Las estaciones avanzan siempre, como una radio real, aunque no se escuchen o la radio esté apagada. Al sintonizar se entra en la canción y el segundo por donde iría la estación.
- Al abrir la app suena sola la última estación escuchada; la primera vez, al terminar el asistente, suena la primera estación. Cuando la abre Windows al iniciar, queda lista pero apagada.
- Spyral vive en el ícono junto al reloj: abre sin ventana (salvo que falte algo por configurar y la haya abierto la persona, no Windows), cerrar la ventana solo la esconde y se sale con "Salir" en el menú del ícono. Abre sola al iniciar Windows (se quita en ese menú).
- Los nombres y canciones se guardan en la PC para abrir rápido. Leer una playlist corta la música, así que una vez al día se comparan con Spotify en silencio, entre dos canciones (una por pausa) o con la radio apagada. La actualización manual (↑ o botón) sí corta la música unos segundos.
- Soloist entrega máximo unas 80 canciones por playlist: las más largas traen una selección distinta en cada lectura (orden aleatorio activado).
- Al abrir la app, cada estación arranca en una canción y un segundo aleatorios. Las siguientes suenan desde el inicio, en orden aleatorio, y la playlist se repite siempre.
- Configuración es una vista dentro de la ventana principal (se vuelve con «← Volver» o Esc); no hay ventana aparte. "Configuración…" del menú del ícono abre la ventana en esa vista y "Abrir Spyral" en la radio.
- Estaciones: «Editar» (junto a «Estaciones») abre una vista para agregar (pegando el enlace de una playlist), cambiar y quitar (siempre queda al menos una; máximo 40). «Guardar cambios» las guarda en `%APPDATA%\com.spyral.app\stations.json` y reinicia la radio unos segundos (la música baja antes); si ese archivo existe, reemplaza a las de `stations.json`. «Volver a las originales» lo borra.
- La tecla del selector (Tab o F1–F12) y el paso del volumen se cambian en Configuración (menú del ícono o botón de la ventana) y se guardan en `settings.json`; `stations.json` solo da el valor inicial.
- Mantener Tab más de 1 s abre el selector; flechas ← → recorren. Con «Sonar mientras recorres las estaciones» (Configuración, activado por defecto): la primera flecha baja la música a silencio y, al quedarse 0,4 s en una estación, esta suena sin soltar Tab (pasar rápido no carga cada una; volver a la que sonaba solo sube el volumen); soltar Tab deja la del centro. Desactivado: soltar Tab sintoniza y solo entonces carga la canción. Con el selector abierto, ↑ ↓ suben y bajan el volumen (el paso de Configuración) y lo muestran, A apaga la radio, R actualiza las playlists y Q guarda en Me gusta la canción que suena (si ya está, solo avisa; nunca la quita); cada toque cuenta una vez. (Se probó F8 y no gustó.)
- Junto a la canción, en la franja y en la ventana, va siempre un corazón de Me gusta: vacío, o relleno si ya está en Me gusta (se pregunta a Spotify al mostrar cada canción).
- Un toque corto de Tab debe seguir funcionando normal en Windows. Alt+Tab, Ctrl+Tab, Shift+Tab y Win+Tab no se tocan.
- Secuencia fija: bajar el volumen poco a poco hasta 0 → play → esperar `track_changed` → seek → subir el volumen poco a poco. Sin estática: se probó y no gustó.
- La ventana nunca roba el foco a la app o juego activo. La ventana principal arranca oculta y sin foco (`"focus": false`); solo lo toma al abrirla a propósito o cuando sale el asistente al abrir Spyral.
- Al abrir Spyral (también al iniciar Windows), cuando la radio queda lista aparece arriba un aviso de unos 3 s: «Spyral está lista · Mantén Tab para elegir estación», o el problema si hay uno. Usa la ventana de la franja, no roba el foco y cede si se pulsa la tecla del selector.
- Si falta Soloist, su clave o la cuenta, si caducó o si Spotify rechazó la clave, la ventana principal muestra un asistente con una sola cosa por pantalla (`src/setupFlow.ts` decide cuál) que avanza solo: descargar Soloist de la página oficial, pegar la clave (va directo al Administrador de credenciales) y elegir «Spyral» en Spotify. Solo muestra lo que falta. La persona hace la descarga: Spotify pide enviarla a su página.
- Spyral busca el ZIP de Soloist en Descargas solo mientras esa pantalla está a la vista, comprueba que cada .exe y .dll lo firmó Spotify AB y cambia solo los archivos del programa en `%USERPROFILE%\Soloist` (`installer.rs`); nunca toca `data` ni `cache`. También vale hacerlo a mano, con soloist.exe en esa carpeta o en una subcarpeta.
- Ventana principal con diseño «Estela» (elegido por el usuario): sin la barra de Windows (`decorations: false`), con barra propia (logo, Beta, Configuración, minimizar, cerrar = esconder); portada grande con la canción al lado, una espiral doble tenue de fondo (nunca encima de imágenes), una mini espiral que gira mientras suena y una cuadrícula de portadas de estaciones. Bajo la canción, en una fila, una barra fina de avance (solo para ver, sin adelantar) y el control de volumen, y en otra todos los botones: con la ventana en su tamaño normal, las 11 estaciones caben sin desplazarse también mientras suena; apagada, un botón «Encender · última estación». Al pasar el mouse o el teclado por una estación, junto al título «Estaciones» se ve qué suena ahí (portada, canción, artista y logo de Spotify), nunca encima de las portadas. En la franja, junto al nombre: «Sonando», «Sintonizando…» o cómo escucharla. El editor ordena con ↑ ↓ (el orden es el de la franja).
- Animación pedida por el usuario: en la franja, al cambiar de estación las portadas se deslizan y la elegida crece (240 ms), y el nombre y la canción aparecen con un fundido. Al abrir la franja no hay deslizamiento. Respeta "reducir movimiento" de Windows.

## Reglas de Spotify (obligatorias)
- Nunca suenan dos canciones a la vez: la nueva empieza cuando la anterior ya está en silencio.
- Mostrar siempre portada, canción, artista y el logo oficial de Spotify (completo, blanco, mínimo 70 px, sin modificar) en lo que suena.
- El nombre y la imagen de cada estación son los de su playlist, tal como los da Spotify: nombre por Soloist, imagen por oEmbed (solo playlists públicas). Nada encima de las imágenes ni recortes. Sin datos: nombre de `stations.json` e ícono propio.
- Uso personal, sin venta. No incluir Soloist en el repositorio ni en el instalador.
- Se reparte con un instalador NSIS solo para el usuario (sin administrador, en español), creado con `npx tauri build`; va en las Releases de GitHub. Desinstalar no borra los datos de `%APPDATA%\com.spyral.app`. El instalador muestra el acuerdo de uso y privacidad (`src-tauri/terms.txt`, UTF-8 con BOM), que Spotify exige aceptar; actualizarlo si cambia qué datos guarda o usa Spyral.
- Nada de logos, tipografías, audios ni nombres de Rockstar/GTA o Spotify en la marca de la app.

## Seguridad
- La API key de Soloist y el permiso de Spotify (refresh token, dura 180 días) van en el Administrador de credenciales de Windows; nunca en código, logs ni git. El Client ID va en `settings.json`.
- El WebSocket escucha solo en 127.0.0.1.
- Solo las copias de prueba (debug) aceptan `SPYRAL_TEST_SOLOIST_HOME`, `SPYRAL_TEST_DOWNLOADS` y `SPYRAL_TEST_CREDENTIAL` (solo nombres `spyral-test/...`), para probar sin tocar el Soloist ni la clave reales. La app instalada las ignora.
- El detector de teclado solo reacciona a las teclas configuradas; nunca guarda ni registra otras.

## Forma de trabajar
- Al preparar o publicar una versión (Windows o Android), leer y seguir `docs/publicar-version.md`: historial del README, texto de la versión y recordatorio a los 3 días para borrar la anterior.
- El usuario no conoce Rust, Tauri ni Kotlin: explicar cada paso y decisión en español y con palabras simples.
- Construir solo el MVP: 11 estaciones oficiales (orden de `stations.json`) y la tecla (Tab) en `stations.json`, selector, transición suave y "Radio apagada".
- Fuera del MVP, no hacer sin pedirlo: pantalla de ajustes, login web, Mac/Linux, animaciones.
- Una tarea a la vez; plan corto antes de tocar más de 3 archivos. La solución más simple gana.
- Manejar siempre estos fallos: Soloist cerrado, versión caducada (código 10), sin internet, sesión no iniciada.
- Interfaz en español; código y commits en inglés. Sin `any` en TypeScript ni `unwrap()` en Rust fuera de tests.
- Una tarea termina cuando pasan `cargo test`, `cargo clippy -- -D warnings`, `npm test` y `npm run build`, y se probó en la app.
- Si algo no se pudo probar, decirlo.
- No hacer commit ni push sin que el usuario lo pida. Cuando lo pida, subir a `main` de https://github.com/Carloz1010/spyral (privado) con la cuenta Carloz1010 (ya fijada en la configuración de git del proyecto), tras revisar que no van claves ni datos personales. Nunca otro repositorio ni otra cuenta; nunca `push --force`.

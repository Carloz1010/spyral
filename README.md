<p align="center"><img src="branding/spyral-logo.svg" width="88" alt="Logo de Spyral"></p>

<h1 align="center">Spyral</h1>

<p align="center">
  <b>Español</b> ·
  <a href="docs/README.en.md">English</a>
</p>

<p align="center"><b>Tus playlists de Spotify, como una radio de verdad.</b><br>
Cada estación sigue sonando aunque no la escuches: al sintonizarla entras en la canción y el segundo por donde va.<br>
Para Windows y Android. Gratis y de código abierto.</p>

<p align="center">
  <a href="https://github.com/Carloz1010/spyral/releases"><b>Descargar</b></a> ·
  <a href="#primeros-pasos"><b>Primeros pasos</b></a> ·
  <a href="#cómo-se-usa"><b>Cómo se usa</b></a> ·
  <a href="#spyral-en-android"><b>Android</b></a>
</p>

<p align="center">
  <a href="https://github.com/Carloz1010/spyral/releases"><img src="https://img.shields.io/github/v/release/Carloz1010/spyral?include_prereleases&label=versi%C3%B3n&color=FF3B5C" alt="Última versión"></a>
  <img src="https://img.shields.io/badge/Windows-10%20%C2%B7%2011-3A3A44" alt="Windows 10 y 11">
  <img src="https://img.shields.io/badge/Android-8%2B-3A3A44" alt="Android 8 o más nuevo">
  <img src="https://img.shields.io/badge/Tauri%202-Rust%20%2B%20React-3A3A44" alt="Tauri 2, Rust y React">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licencia-MIT-FF3B5C" alt="Licencia MIT"></a>
</p>

<p align="center"><img src="docs/demo.gif" width="900" alt="Recorriendo las estaciones en la franja de Spyral: las portadas se deslizan y cada estación empieza a sonar"><br>
<sub>Mantén Tab y la franja de estaciones aparece arriba, sobre lo que estés haciendo.</sub></p>

Spyral es un reproductor especial que usa Spotify para que escuches tus playlists como **estaciones de radio**. Cada
estación sigue sonando aunque no la escuches: al sintonizarla entras en la canción y el segundo por donde va, y no puedes
saltar ni elegir la siguiente. Así vuelves a descubrir música por casualidad, fuera de lo que siempre te recomienda el
algoritmo.

Trae **11 playlists oficiales de Spotify**, de reguetón y salsa a rock y electrónica, para que encuentres canciones
nuevas desde el primer día. Son solo el punto de partida: puedes cambiarlas por las tuyas y
[armar tu radio a tu gusto](#cambiar-las-estaciones).

> **Beta.** La uso a diario, pero todavía puede cambiar.
>
> Spyral es un proyecto personal, sin venta. No es de Spotify ni está respaldado por Spotify.

## Qué puedes hacer

| Función | Qué hace |
|---|---|
| **Franja de estaciones** | Mantén Tab, muévete con ← → y cada estación suena al detenerte en ella. Nunca le quita el foco a tu programa |
| **Siempre avanzan** | Las estaciones siguen aunque la radio esté apagada, así que nunca vuelves al mismo punto |
| **Tus propias estaciones** | Pega el enlace de una playlist para agregarla; cámbialas, quítalas y ordénalas (hasta 40) |
| **Qué suena ahora** | Pasa el mouse por una estación para ver su canción sin cambiarte |
| **Me gusta** | Pulsa Q en la franja para guardar la canción en tus Me gusta (opcional) |
| **Sin estorbar** | Vive junto al reloj, abre con Windows si quieres y cambia de estación con una transición suave |

No hay pausa ni saltar canción, a propósito: cambias de estación o apagas la radio.

| Ventana principal | Editor de estaciones |
|---|---|
| ![Ventana principal con la canción que suena y las estaciones](docs/window.png) | ![Editor para agregar, cambiar, quitar y ordenar estaciones](docs/stations.png) |

## Qué necesitas

Léelo primero: Spyral pide unos pasos más que un programa normal, porque cada persona usa **su propio** acceso a Spotify.

- **Windows 10 u 11** (x64).
- **Spotify Premium.** Soloist no funciona con cuentas gratis.
- **[Spotify Soloist](https://developer.spotify.com/documentation/soloist)**, el reproductor oficial de Spotify para
  desarrolladores. Spyral lo usa para sonar. No viene incluido porque no se puede repartir.
- **Tu propia clave de Soloist**, del panel de Spotify para desarrolladores. Es personal: no la compartas.

## Primeros pasos

### 1. Instala Spyral

Descarga el archivo `x64-setup.exe` de [Releases](https://github.com/Carloz1010/spyral/releases) y ábrelo. Se instala solo
para tu usuario y no pide permisos de administrador.

> **Lo más probable es que Windows te avise** («Windows protegió tu PC»). Es normal: el instalador no tiene firma
> digital. Pulsa **Más información → Ejecutar de todas formas**, y solo con el instalador de este repositorio.

### 2. Sigue el asistente

Abre Spyral: la primera vez, un asistente te lleva de la mano, una cosa por pantalla.

1. **Descarga Soloist.** Se abre la página oficial de Spotify: descarga el archivo de Windows x86_64 y déjalo en
   Descargas. Spyral lo encuentra, comprueba que lo firmó Spotify y lo instala solo.
2. **Crea tu clave.** Se abre tu panel de Spotify: genera la clave de Soloist, cópiala y pulsa **Pegar** en Spyral.
3. **Conecta tu Spotify.** Abre Spotify en la PC o en un teléfono con el mismo wifi, toca el ícono de dispositivos y
   elige **Spyral**.

Al terminar suena la primera estación. Mantén Tab para cambiarla. Si usas el historial del portapapeles (Win+V), borra
la clave de ahí.

<details>
<summary><b>Hacerlo a mano, sin el asistente</b></summary>

1. Descomprime Soloist de modo que quede `C:\Users\TuNombre\Soloist\soloist.exe`.
2. Abre el menú Inicio, busca **Administrador de credenciales** y entra en
   **Credenciales de Windows → Agregar una credencial genérica**.
3. Llena **Dirección de red:** `radio-escritorio/soloist`, **Nombre de usuario:** `soloist` y **Contraseña:** tu clave
   de Soloist. Pulsa **Aceptar**.

</details>

<details>
<summary><b>Actualizar, desinstalar y versiones caducadas de Soloist</b></summary>

- **Actualizar:** instala la versión nueva encima. Tus ajustes y estaciones se conservan.
- **Desinstalar:** *Configuración de Windows → Aplicaciones → Spyral*. Tus datos quedan en `%APPDATA%\com.spyral.app`;
  borra esa carpeta si no los quieres. La clave de Soloist sigue en el Administrador de credenciales hasta que la quites.
- **Soloist caduca:** cada versión deja de funcionar 90 días después de creada. Cuando pase, el asistente vuelve a
  aparecer: descarga la nueva y Spyral la cambia. Tu clave y tu cuenta se conservan.

</details>

<details>
<summary><b>Activar Me gusta (opcional)</b></summary>

Para guardar canciones con Q necesitas tu propia app en el
[panel de Spotify para desarrolladores](https://developer.spotify.com/dashboard). Es gratis y se hace una sola vez; los
mismos pasos están en **Configuración → Me gusta**. El panel está en inglés: los nombres entre «» son los que verás.

1. Abre el panel e inicia sesión con tu cuenta de Spotify.
2. Pulsa «Create app». En «App name» escribe Spyral y en «App description» la que quieras.
3. En «Redirect URIs» escribe `http://127.0.0.1:8000/callback` y pulsa «Add».
4. Marca «I understand and agree…» y pulsa «Save». Se abre la página de tu app.
5. Arriba, en «Client ID», copia el código de 32 letras y números (el «Client secret» no hace falta), pégalo en Spyral y
   pulsa **Conectar**. Acepta en el navegador: el permiso dura 180 días.

¿Ya creaste la app en el teléfono? Usa la misma: en su página pulsa «Edit», agrega la dirección del paso 3 en «Redirect
URIs» con «Add» y pulsa «Save».

</details>

## Cómo se usa

Mantén **Tab** un segundo para abrir la franja. Un toque corto de Tab, Alt+Tab, Ctrl+Tab y Win+Tab siguen igual.

| Mientras mantienes Tab | |
|---|---|
| <kbd>←</kbd> <kbd>→</kbd> | Cambiar de estación |
| <kbd>↑</kbd> <kbd>↓</kbd> | Volumen |
| <kbd>A</kbd> | Apagar la radio |
| <kbd>R</kbd> | Volver a leer las playlists (la música se detiene unos segundos) |
| <kbd>Q</kbd> | Guardar la canción en Me gusta |

En **Configuración** puedes cambiar la tecla (Tab o F1–F12), el paso del volumen, si las estaciones suenan mientras las
recorres y si Spyral abre con Windows.

La franja se ve sobre los juegos en modo «Sin bordes», pero no en pantalla completa exclusiva: es un límite de Windows.

### Cambiar las estaciones

Pulsa **Editar**, junto a «Estaciones». En Spotify usa **Compartir → Copiar enlace** en la playlist que quieras y pégalo
en «Agregar estación». Al pulsar **Guardar cambios** la radio se reinicia unos segundos. Solo las playlists públicas
muestran su portada. **Volver a las originales** recupera las 11 estaciones de fábrica.

## Spyral en Android

También hay una versión para el teléfono (**beta**). En vez de una tecla, tiene una **rayita roja** en el borde de la
pantalla: la arrastras y aparece el menú con las portadas de tus estaciones, encima de cualquier app.

| La radio | La barra lateral | La guía |
|---|---|---|
| <img src="docs/android-radio.png" width="260" alt="Pantalla de Spyral: la canción que suena y las estaciones"> | <img src="docs/android-bar.png" width="260" alt="Menú de la barra lateral con las portadas"> | <img src="docs/android-guide.png" width="260" alt="Bienvenida con los pasos para crear la app de Spotify"> |

### Qué necesitas

- Un teléfono con **Android 8 o más nuevo**.
- **La app de Spotify** con tu cuenta **Premium**: la música sale de ella. En el teléfono no se usa Soloist.
- **Tu propia app en el panel de Spotify** (gratis, se hace una vez). Si ya la creaste para Me gusta en el PC, usa la misma.

### 1. Instala Spyral

En [Releases](https://github.com/Carloz1010/spyral/releases) descarga el archivo `Spyral-android-….apk` desde el teléfono y
ábrelo. Android te pedirá permitir instalar apps de ese origen (el navegador o Archivos): permítelo solo para esto. Al
abrir Spyral aparece el acuerdo de uso y privacidad; nada se conecta a Spotify antes de que toques **Acepto**.

### 2. Crea tu app de Spotify

La bienvenida de Spyral te guía con estos mismos pasos y botones para copiar cada dato. El panel es más cómodo en un
computador: **Enviar los datos** te los manda (por WhatsApp o correo) para tenerlos a mano. El panel está en inglés: los
nombres entre «» son los que verás.

1. Abre el [panel de Spotify para desarrolladores](https://developer.spotify.com/dashboard) e inicia sesión con tu
   cuenta de Spotify.
2. Pulsa «Create app». En «App name» escribe Spyral y en «App description» algo como «Mi radio». «Website» puede quedar
   vacío.
3. En «Redirect URIs» pega `spyral://callback` y pulsa «Add».
4. Marca la casilla «I understand and agree…» y pulsa «Save». Se abre la página de tu app.
5. Junto a «App details» pulsa «Edit» y baja hasta «Android packages». En «Package name» pega `com.spyral.app` y en
   «Package SHA1 fingerprint» la **huella** que te muestra Spyral. Pulsa «Add» y luego «Save», al final de la página.
6. Arriba, en «Client ID», copia el código de 32 letras y números y pégalo en Spyral.

¿Ya tenías una app (por ejemplo, la de Me gusta en el PC)? Ábrela, pulsa «Edit» y haz solo los pasos 3 y 5.

### 3. Termina la bienvenida

Toca **Dar permiso a Spotify** y acepta en la pantalla de Spotify. Después casi nunca vuelve: solo un momento
cuando Spyral necesita leer las duraciones de canciones nuevas. Luego permite **Mostrar sobre
otras apps** (es la barra lateral; Android lo avisa con una notificación suya). En Xiaomi pon la batería de Spyral en **Sin restricciones**
para que la radio no se corte con la pantalla apagada.

### Cómo se usa

- **La rayita roja:** arrástrala hacia dentro (o tócala) para abrir el menú. Desliza las portadas y la estación que
  dejes en el centro suena al quedarte un momento. Ahí también están **Apagar**, **Actualizar** y el corazón de
  **Me gusta**.
- La rayita se sube o baja arrastrándola por el borde, y en **Configuración** puedes pasarla al borde izquierdo.
- **Para quitar la rayita**, arrástrala hacia abajo y suéltala en la **X**. La música sigue, y la rayita vuelve al abrir
  Spyral.
- **La pantalla de Spyral** muestra lo que suena y todas tus estaciones. Mantén el dedo sobre una para ver qué suena ahí
  sin cambiarte. **Editar** funciona como en el PC: pega el enlace de una playlist para agregarla.

Ten en cuenta:

- **Cerrar Spotify corta la música** (por ejemplo, quitándolo de recientes), porque el sonido sale de Spotify. Spyral lo
  nota y en unos segundos vuelve a sintonizar. Para evitarlo, fija Spotify en recientes (en Xiaomi: mantén presionada
  su tarjeta y toca el candado).
- **Cerrar la pantalla de Spyral no apaga la radio:** la rayita sigue ahí. Para apagarla del todo toca
  **Salir** en el menú de la rayita.
- **Actualizar:** instala el `.apk` nuevo encima; tus ajustes y estaciones se conservan. Si tenías una copia de prueba
  instalada desde el código, desinstálala primero (está firmada con otra llave). **Desinstalar** borra todo lo que
  Spyral guardó en el teléfono.
- Las playlists privadas suenan, pero sin su portada ni su nombre de Spotify: esos datos solo se pueden leer de las
  públicas.

## Privacidad

Spyral no tiene cuentas, estadísticas ni seguimiento, ni servidor propio. En las dos apps, **Configuración → Tus
datos** muestra lo mismo que esta sección.

**Lo que Spyral nunca toma:** tu contraseña ni tu correo (inicias sesión en Spotify, no en Spyral); lo que escribes o
haces en otras apps (en el PC solo reacciona a sus teclas; en el teléfono, solo a los toques sobre su barra); tus
archivos, fotos, contactos, ubicación, otras playlists ni historial. Nada sale hacia el autor ni hacia terceros: solo se
habla con Spotify.

| | |
|---|---|
| **En tu PC** | Ajustes, estaciones y los nombres y canciones de tus playlists, en `%APPDATA%\com.spyral.app`; archivos temporales de la ventana en `%LOCALAPPDATA%\com.spyral.app`. Soloist guarda tu sesión en su propia carpeta |
| **En el Administrador de credenciales** | Tu clave de Soloist y, si lo activaste, el permiso de Me gusta. Nunca en un archivo |
| **En internet** | Solo Spotify: Soloist reproduce la música y Spyral le pide las portadas, si hay conexión y, si lo activaste, los Me gusta |
| **Teclado** | Spyral solo reacciona a sus teclas. Nunca guarda ni registra lo que escribes |
| **En tu teléfono** | Ajustes, tu Client ID, estaciones, canciones y portadas en la carpeta privada de Spyral, sin copias de seguridad de Android. El permiso de Spotify dura una hora y solo vive en la memoria. Me gusta va siempre conectado: Spyral pregunta si cada canción está ahí y guarda la que suena cuando tocas el corazón |

Para desconectar Me gusta usa **Configuración → Me gusta → Desconectar**, o quita el acceso en tu
[cuenta de Spotify](https://www.spotify.com/account/apps/). El instalador muestra el
[acuerdo de uso y la política de privacidad](src-tauri/terms.txt) antes de instalar; en Android aparece al abrir Spyral la
primera vez.

## Historial de versiones

En [Releases](https://github.com/Carloz1010/spyral/releases) están solo la última versión de Windows y la última de
Android. Aquí queda lo que trajo cada una.

<details open>
<summary><b>Windows</b></summary>

**0.3.0-beta** · 27 de diciembre de 2026

- Primeros pasos más cortos: un asistente nuevo que se abre solo, con una cosa por pantalla.
- Spyral encuentra Soloist en Descargas, comprueba que lo firmó Spotify y lo instala solo, también cuando caduca.
- La clave se pega con un botón, y al terminar suena sola la primera estación.
- Mientras suena una canción, todas las estaciones caben en la ventana sin desplazarse.
- Si una playlist no responde al leerla por primera vez, Spyral la pide de nuevo.

**0.2.1-beta** · 21 de diciembre de 2026

- Configuración muestra **tus datos**: lo que Spyral usa y lo que nunca toma.
- Pasos de Me gusta al día con el panel de Spotify, y cómo reusar la app creada en el teléfono.
- Acuerdo de uso y privacidad actualizado para cubrir también el teléfono.
- Los botones de Spyral solo abren páginas conocidas de Spotify.

**0.2.0-beta** · 14 de diciembre de 2026

- Las estaciones suenan mientras las recorres, sin soltar Tab.
- Tus propias estaciones: agrega, cambia, quita y ordena playlists.
- Ventana nueva, con portada grande, avance de la canción, volumen y botón de encender.
- Qué suena en cada estación al pasar el mouse, sin cambiarte.
- Asistente para instalar Soloist y guardar tu clave.
- Corazón de Me gusta siempre visible.
- Mejor aviso cuando Spotify pide esperar.
- Acuerdo de uso y privacidad al instalar.

**0.1.0-beta** · 13 de diciembre de 2026

- Primera versión: la franja que se abre con Tab, 11 estaciones que avanzan solas y Me gusta con Q.

</details>

<details open>
<summary><b>Android</b></summary>

**0.1.1-beta** · 27 de diciembre de 2026

- Menos notificaciones: Spyral ya no pide permiso para mostrar las suyas.
- La barra se quita arrastrándola a una X, y la música sigue.
- «Salir» en el menú de la barra.
- Arreglado: Spyral podía decir «apagada» con la música sonando si Spotify tardaba en despertar.

**0.1.0-beta** · 21 de diciembre de 2026

- Primera versión: barra lateral con las portadas, pantalla de lo que suena, editor de estaciones, Me gusta y una
  bienvenida paso a paso.

</details>

## Desarrollo

Spyral está hecho con [Tauri 2](https://v2.tauri.app): Rust para el teclado, Soloist y la radio, y React con TypeScript
para la interfaz. Necesitas [Node.js](https://nodejs.org) LTS, [Rust](https://rustup.rs) y los
[requisitos de Tauri](https://v2.tauri.app/start/prerequisites/).

```powershell
npm install
npx tauri dev     # abrirlo
npx tauri build   # crear el instalador en src-tauri\target\release\bundle\nsis
```

Antes de proponer un cambio, deben pasar:

```powershell
npm run build
cd src-tauri
cargo test
cargo clippy -- -D warnings
```

¿Encontraste un problema o tienes una idea? [Abre un issue](https://github.com/Carloz1010/spyral/issues). Nunca pegues
ahí tu clave de Soloist.

## Licencia

El código tiene [licencia MIT](LICENSE). No cubre:

- **El nombre, el logo, las portadas de Spotify ni Soloist**, que son de Spotify y de sus dueños. Al usar Spyral también
  aplican los [términos de Spotify](https://developer.spotify.com/terms).
- **La fuente [Barlow](https://github.com/jpt/barlow)**, con licencia
  [SIL Open Font License 1.1](src/assets/fonts/OFL.txt).

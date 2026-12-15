<p align="center"><img src="branding/spyral-logo.svg" width="88" alt="Logo de Spyral"></p>

<h1 align="center">Spyral</h1>

<p align="center">
  <b>Español</b> ·
  <a href="docs/README.en.md">English</a>
</p>

<p align="center"><b>Convierte tus playlists de Spotify en estaciones de radio en tu escritorio.</b><br>
Mantén una tecla, elige una estación y suelta. Sin saltar canciones ni elegir la siguiente.<br>
Para Windows 10 y 11. Gratis y de código abierto.</p>

<p align="center">
  <a href="https://github.com/Carloz1010/spyral/releases"><b>Descargar</b></a> ·
  <a href="#primeros-pasos"><b>Primeros pasos</b></a> ·
  <a href="#cómo-se-usa"><b>Cómo se usa</b></a>
</p>

<p align="center">
  <a href="https://github.com/Carloz1010/spyral/releases"><img src="https://img.shields.io/github/v/release/Carloz1010/spyral?include_prereleases&label=versi%C3%B3n&color=FF3B5C" alt="Última versión"></a>
  <img src="https://img.shields.io/badge/Windows-10%20%C2%B7%2011-3A3A44" alt="Windows 10 y 11">
  <img src="https://img.shields.io/badge/Tauri%202-Rust%20%2B%20React-3A3A44" alt="Tauri 2, Rust y React">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licencia-MIT-FF3B5C" alt="Licencia MIT"></a>
</p>

<p align="center"><img src="docs/demo.gif" width="900" alt="Recorriendo las estaciones en la franja de Spyral: las portadas se deslizan y cada estación empieza a sonar"><br>
<sub>Mantén Tab y la franja de estaciones aparece arriba, sobre lo que estés haciendo.</sub></p>

Hice Spyral para volver a descubrir música sin tener que buscarla. Cada **estación** es una playlist de Spotify que avanza
sola, como una radio de verdad, aunque no la estés escuchando: la sintonizas y entras en la mitad de lo que esté sonando.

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

### 2. Agrega Soloist y tu clave

Abre Spyral desde su ícono junto al reloj. Un asistente te guía en tres pasos:

1. **Abrir la descarga** abre la página oficial de Spotify. Descarga el archivo de Windows (x86_64).
2. **Abrir la carpeta** crea y abre la carpeta `Soloist` en tu carpeta de usuario. Descomprime todo ahí.
3. **Abrir mi panel** abre tu panel de Spotify. Crea la clave de Soloist, pégala en Spyral y pulsa **Guardar**.

Al final pulsa **Comprobar**. Si usas el historial del portapapeles (Win+V), borra la clave de ahí.

<details>
<summary><b>Hacerlo a mano, sin el asistente</b></summary>

1. Descomprime Soloist de modo que quede `C:\Users\TuNombre\Soloist\soloist.exe`.
2. Abre el menú Inicio, busca **Administrador de credenciales** y entra en
   **Credenciales de Windows → Agregar una credencial genérica**.
3. Llena **Dirección de red:** `radio-escritorio/soloist`, **Nombre de usuario:** `soloist` y **Contraseña:** tu clave
   de Soloist. Pulsa **Aceptar**.

</details>

### 3. Conecta tu cuenta de Spotify

Abre Spotify en la misma PC, toca el ícono de dispositivos y elige **Spyral**. Listo: mantén Tab.

<details>
<summary><b>Actualizar, desinstalar y versiones caducadas de Soloist</b></summary>

- **Actualizar:** instala la versión nueva encima. Tus ajustes y estaciones se conservan.
- **Desinstalar:** *Configuración de Windows → Aplicaciones → Spyral*. Tus datos quedan en `%APPDATA%\com.spyral.app`;
  borra esa carpeta si no los quieres. La clave de Soloist sigue en el Administrador de credenciales hasta que la quites.
- **Soloist caduca:** cada versión deja de funcionar 90 días después de creada. Cuando pase, el asistente vuelve a
  aparecer: descarga la nueva y reemplaza los archivos de la carpeta `Soloist`.

</details>

<details>
<summary><b>Activar Me gusta (opcional)</b></summary>

Para guardar canciones con Q necesitas tu propia app en el panel de Spotify para desarrolladores:

1. En Spyral abre **Configuración → Me gusta** y sigue los pasos. Crea una app con la Redirect URI
   `http://127.0.0.1:8000/callback` y la **Web API**.
2. Copia su **Client ID** (el *client secret* no hace falta), pégalo en Spyral y pulsa **Conectar**.
3. Acepta en el navegador. El permiso dura 180 días.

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

## Privacidad

Spyral no tiene cuentas, estadísticas ni seguimiento, ni servidor propio.

| | |
|---|---|
| **En tu PC** | Ajustes, estaciones y los nombres y canciones de tus playlists, en `%APPDATA%\com.spyral.app`; archivos temporales de la ventana en `%LOCALAPPDATA%\com.spyral.app`. Soloist guarda tu sesión en su propia carpeta |
| **En el Administrador de credenciales** | Tu clave de Soloist y, si lo activaste, el permiso de Me gusta. Nunca en un archivo |
| **En internet** | Solo Spotify: Soloist reproduce la música y Spyral le pide las portadas, si hay conexión y, si lo activaste, los Me gusta |
| **Teclado** | Spyral solo reacciona a sus teclas. Nunca guarda ni registra lo que escribes |

Para desconectar Me gusta usa **Configuración → Me gusta → Desconectar**, o quita el acceso en tu
[cuenta de Spotify](https://www.spotify.com/account/apps/). El instalador muestra el
[acuerdo de uso y la política de privacidad](src-tauri/terms.txt) antes de instalar.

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

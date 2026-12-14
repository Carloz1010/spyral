# Spyral

Radio de escritorio para Windows. Mantienes pulsada una tecla, eliges una estación con las flechas y al soltar empieza a sonar. Cada estación es una playlist de Spotify que avanza sola, como una radio de verdad, aunque no la estés escuchando.

La idea es descubrir canciones por casualidad dejando sonar una estación, fuera de lo que siempre te recomienda el algoritmo.

> **Versión beta (0.1.0-beta):** ya se usa a diario, pero todavía puede cambiar y tener detalles por pulir.
>
> Proyecto personal, sin venta. Spyral no es de Spotify ni está respaldado por Spotify.

## Qué necesitas (cada persona lo suyo)

- **Windows 10 u 11.**
- **Spotify Premium.** Soloist no funciona con cuentas gratis.
- **Tu propia clave de Soloist.** Soloist es el reproductor oficial de Spotify para desarrolladores que usa Spyral para sonar. La clave es personal: no la compartas ni la pidas prestada.
- **Soloist, de la página oficial:** https://developer.spotify.com/documentation/soloist. El asistente de Spyral te lleva ahí. Spyral no lo incluye y no se puede repartir.
- **Tu propia app en el panel de Spotify**, solo si quieres guardar canciones en Me gusta con la tecla Q. Cada app acepta como máximo a su dueño y a 5 personas más, por eso es mejor que cada uno tenga la suya.

## Instalación

### 1. Spyral

1. Descarga `Spyral_0.1.0-beta_x64-setup.exe` de la sección **Releases** de este repositorio.
2. Ábrelo. Lo más probable es que Windows muestre un aviso azul o rojo, **"Windows protegió tu PC"** (en inglés, *"Windows protected your PC"*). Es normal: sale con casi cualquier programa nuevo que no tiene firma digital (un certificado de pago) y que todavía pocas personas han descargado. Para seguir:
   1. Pulsa **Más información** (*More info*).
   2. Aparece "Editor: Editor desconocido" (*Unknown publisher*) y un botón nuevo: pulsa **Ejecutar de todas formas** (*Run anyway*).

   Hazlo solo con el instalador descargado de las Releases de este repositorio.
3. Sigue el instalador. No pide permisos de administrador: se instala solo para tu usuario en `%LOCALAPPDATA%\Spyral` y crea accesos directos en el escritorio y en el menú Inicio.

Para **actualizar**, instala la versión nueva encima: tus ajustes, estaciones y permisos se conservan. Para **desinstalar**, ve a *Configuración de Windows → Aplicaciones* y busca Spyral.

### 2. Soloist y tu clave (el asistente te guía)

Spyral vive en el ícono junto al reloj. La primera vez avisará arriba "Falta Soloist": abre Spyral desde ese ícono y verás el asistente con tres pasos:

1. **Abrir la descarga:** abre la página oficial de Soloist. En «Download archives» descarga el archivo de Windows (x86_64).
2. **Abrir la carpeta:** crea la carpeta `Soloist` en tu carpeta de usuario y la abre. Descomprime ahí todo lo que trae el ZIP.
3. **Abrir mi panel:** abre tu panel de Spotify para desarrolladores, en «Spotify Soloist API Key». Acepta los términos si los pide, genera la clave, pégala en el asistente y pulsa **Guardar**. La clave va directo al **Administrador de credenciales de Windows**: no se guarda en ningún archivo ni se vuelve a mostrar.

Al final pulsa **Comprobar**. Si copiaste la clave y usas el historial del portapapeles (Win+V), bórrala de ahí.

Cada versión de Soloist caduca. Cuando caduque, el asistente vuelve a aparecer: descarga la nueva y reemplaza los archivos de la carpeta `Soloist`.

<details>
<summary>Hacerlo a mano, sin el asistente</summary>

1. Descomprime Soloist de modo que quede `C:\Users\TuNombre\Soloist\soloist.exe`.
2. Abre el menú Inicio, busca **Administrador de credenciales** y entra en **Credenciales de Windows → Agregar una credencial genérica**.
3. Llena **Dirección de red:** `radio-escritorio/soloist`, **Nombre de usuario:** `soloist` y **Contraseña:** tu clave de Soloist. Pulsa **Aceptar**.

</details>

### 3. Conectar tu cuenta de Spotify

La primera vez Spyral dirá "Falta conectar tu cuenta":

1. Abre Spotify en esa misma PC.
2. Toca el ícono de dispositivos y elige **Spyral**. Spyral sigue solo.

## Cómo se usa

Spyral vive en el ícono junto al reloj. Cerrar la ventana solo la esconde; para salir usa **Salir** en el menú del ícono.

- **Mantén Tab** más de un segundo: se abre el selector de estaciones.
- **← →**: cambiar de estación. Al detenerte en una suena enseguida, sin soltar Tab; al soltarlo se queda. (Si prefieres que cambie solo al soltar Tab, desactiva «Sonar mientras recorres las estaciones» en Configuración.)
- Con el selector abierto:
  - **↑ ↓** suben y bajan el volumen.
  - **A** apaga la radio.
  - **R** actualiza las playlists.
  - **Q** guarda en Me gusta la canción que suena. El corazón junto a la canción se rellena cuando ya está en tus Me gusta.
- Un toque corto de Tab sigue funcionando normal, igual que Alt+Tab.

No hay pausa ni saltar canción: como en la radio, solo cambias de estación o la apagas.

En la ventana de Spyral también puedes:
- cambiar el **volumen** con su control, debajo de la canción;
- ver cuánto lleva la canción, en la barra fina (no se puede adelantar);
- con la radio apagada, pulsar **Encender** para volver a la última estación;
- pasar el mouse por una estación para ver **qué suena ahí ahora**, sin cambiarte.

En **Configuración** (menú del ícono o botón de la ventana) puedes cambiar la tecla del selector (Tab o F1–F12), el paso del volumen, el inicio con Windows y la cuenta de Spotify.

## Me gusta con la tecla Q (opcional)

1. En Spyral abre **Configuración** y baja hasta **Me gusta**.
2. Sigue los pasos que aparecen ahí para crear tu app en el panel de desarrolladores de Spotify:
   - Nombre: Spyral.
   - Redirect URI: `http://127.0.0.1:8000/callback`
   - API: Web API.
3. Copia el **Client ID** (el *Client secret* no hace falta), pégalo en Spyral y pulsa **Conectar**.
4. Acepta en el navegador. El permiso dura 180 días y queda guardado en el Administrador de credenciales.

## Cambiar las estaciones

Pulsa **Editar**, junto a «Estaciones» en la ventana de Spyral:

- **Agregar:** en Spotify, en la playlist que quieras, pulsa **Compartir → Copiar enlace** y pégalo en «Agregar estación».
- **Cambiar:** pega el enlace de otra playlist en lugar de una estación.
- **Quitar:** siempre queda al menos una.
- **↑ ↓:** cambian el orden, que es el mismo de la franja.

Pulsa **Guardar cambios**: la radio se reinicia unos segundos y lee las playlists nuevas. El nombre y la portada son los de Spotify (solo las playlists públicas muestran su portada). Tu lista se guarda en `%APPDATA%\com.spyral.app\stations.json`, así que actualizar Spyral no la borra. **Volver a las originales** recupera las 11 estaciones de fábrica.

## Tus datos

- Tu volumen, tu última estación, tus estaciones y tus ajustes se guardan en `%APPDATA%\com.spyral.app`.
- La clave de Soloist y el permiso de Me gusta están en el Administrador de credenciales de Windows.
- Spyral solo recibe órdenes desde tu propia PC (127.0.0.1), y el detector de teclado solo reacciona a sus teclas; no guarda ni registra lo que escribes.

## Créditos

- Fuente [Barlow](https://github.com/jpt/barlow), de The Barlow Project Authors, con licencia SIL Open Font License 1.1 (`src/assets/fonts/OFL.txt`).

## Compilarlo tú mismo

Solo si quieres cambiar el código. Necesitas:
- [Node.js](https://nodejs.org) LTS.
- [Rust](https://rustup.rs).
- Las herramientas de compilación de C++ de Visual Studio (ver los [requisitos de Tauri](https://v2.tauri.app/start/prerequisites/)).

```powershell
npm install
npx tauri build
```

El instalador queda en `src-tauri\target\release\bundle\nsis\`. La primera vez, Tauri descarga NSIS (unos 2 MB), la herramienta que arma el instalador. Con `npx tauri build --no-bundle` sale solo el programa, en `src-tauri\target\release\spyral.exe`.

Antes de proponer un cambio, deben pasar:

```powershell
cd src-tauri; cargo test; cargo clippy -- -D warnings; cd ..
npm run build
```

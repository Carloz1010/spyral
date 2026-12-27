# Asistente de instalación de Windows, más corto: diseño

Fecha: 2026-12-27. Estado: aprobado y construido el mismo día. El usuario hizo el recorrido con su clave y su cuenta: conectó y se leyeron las playlists.

## Para qué
A Carlos le encanta Spyral y cree que puede gustarle a más gente, pero siente que los pasos para empezar la limitan. La meta es que una persona que no lo conoce la instale y la oiga sin rendirse a mitad de camino.

## Metas
- De unas 8 acciones a unas 4: descargar Soloist, crear la clave, pegarla y elegir «Spyral» en Spotify.
- Una sola cosa por pantalla, y Spyral avanza solo cuando detecta que ya se hizo.
- Cuando Soloist caduque (90 días después de creada cada versión), solo se repite la descarga.

## No metas
- Quitar Premium, la clave propia de Soloist o la conexión desde la app de Spotify: los exige Spotify.
- Android (irá después, con la misma idea), Me gusta y la firma digital del instalador (el aviso «Windows protegió tu PC» sigue igual).

## Anti-metas (sería un fracaso aunque funcione)
- Instalar un archivo que no sea de Spotify.
- Borrar la sesión de Spotify guardada en la carpeta `Soloist` al actualizar.
- Mostrar, registrar o guardar la clave fuera del Administrador de credenciales.

## Formas consideradas
1. **La persona descarga y Spyral hace el resto** (elegida). Spyral abre la página oficial, nota el ZIP en Descargas y lo instala. Respeta lo que pide Spotify: no repartir Soloist y enviar a la gente a su página.
2. **Spyral descarga Soloist solo.** Ahorra un clic más, pero la documentación de Spotify no dice si se permite. Se descarta mientras no lo aclare.
3. **Mejorar solo los textos de hoy.** Es lo más barato, pero deja lo más pesado: descomprimir y copiar archivos.

## Las pantallas
Arriba, una línea de progreso con cuatro puntos. Abajo, discretos, «Hacerlo a mano» y «Configuración».

0. **Antes de empezar.** «Necesitas Spotify Premium y unos minutos». Botón «Empezar». Solo sale si faltan Soloist y la clave.
1. **Descarga Soloist.** Botón «Abrir la página de Spotify» y qué archivo elegir («Windows x86_64»). Debajo, el estado: «Esperando la descarga…» → «Instalando…» → avanza.
2. **Tu clave.** Botón «Crear mi clave» (abre `developer.spotify.com/dashboard/soloist`) y un campo oculto con botón «Pegar». Al pegar se guarda y se comprueba, sin botón «Guardar».
3. **Conecta Spotify.** Un dibujo propio del ícono de dispositivos y de la lista con «Spyral». Sirve la app de Spotify de esta PC o la de un teléfono en la misma red. Avanza al detectar la conexión.
4. **Listo.** «Leyendo tus playlists: 3 de 11» y, al terminar, suena la primera estación. Enseña «Mantén Tab para elegir estación» (con la tecla configurada). Botón «Ir a la radio».

Si algo ya está hecho, su pantalla se salta. Al cerrar y volver a abrir se sigue donde iba.

Otros casos, con las mismas pantallas:
- **Soloist caducó:** solo la pantalla 1, con el título «Esta versión de Soloist caducó». La clave y la cuenta se conservan.
- **Clave rechazada:** solo la 2, con «Spotify rechazó la clave».
- **Se perdió la sesión:** solo la 3.

## Abrir la ventana la primera vez
Hoy Spyral abre sin ventana y solo muestra un aviso de 3 s, así que alguien nuevo no ve el asistente. Cambio: si falta algo por configurar **y la abrió la persona** (no Windows al iniciar), se muestra la ventana. Con todo configurado sigue abriendo sin ventana, como hoy.

## Cambios a reglas de CLAUDE.md
- «La primera vez abre apagada» pasa a: al terminar el asistente por primera vez, suena la primera estación. Después todo sigue igual.
- «Arranca oculta y sin foco» suma la excepción de arriba.
- La regla del asistente de 3 pasos se reemplaza por este flujo.

## Cómo detecta e instala Soloist
- Solo mientras la pantalla 1 está visible, mira una vez por segundo la carpeta Descargas y solo nombres `soloist_release_windows_x86_64*.zip`; toma el más reciente. No lee ni guarda nada de los demás archivos.
- Lo descomprime con `tar.exe` de Windows (`System32`) en una carpeta temporal dentro de `Soloist`.
- Antes de usarlo comprueba que `soloist.exe` tenga firma digital válida de **Spotify AB**, con `Get-AuthenticodeSignature` de PowerShell. Si no, no lo instala, borra lo descomprimido y avisa.
- Cierra el Soloist que quedara abierto y reemplaza solo los archivos del programa. Nunca toca `data` (la sesión) ni `cache`. No borra el ZIP de Descargas.
- Si es idéntico al que ya estaba (un ZIP viejo cuando Soloist caducó), sigue esperando y lo dice.
- Sin librerías nuevas.

## Si algo falla
| Qué pasa | Qué ve la persona |
|---|---|
| La descarga sigue a medias | «Esperando la descarga…»; solo es un error si el archivo deja de crecer y no abre |
| Lo guardó en otra carpeta o no se detecta | «¿No avanza?» muestra la forma manual de hoy: abrir la carpeta y copiar los archivos |
| La firma no es de Spotify | «Ese archivo no es el oficial de Spotify. Descárgalo desde el botón.» |
| No se pudo copiar | «No se pudo instalar» y «Reintentar» |
| Lo pegado no parece una clave | El mensaje de hoy, y el campo se vacía |
| Sin internet | El mensaje de hoy; vuelve solo |

## También cambia
- `README.md` y `docs/README.en.md`: Primeros pasos.
- `src-tauri/terms.txt`: una línea que diga que, durante la instalación, Spyral busca el ZIP de Soloist en Descargas. Como cambia su fecha, Android volverá a mostrar el acuerdo en su próxima versión.

## Lo que se vio al construir
- Un ZIP hecho con los archivos reales de Soloist se instala en unos 4 s, con la firma comprobada. El ZIP real que descargó el usuario también se instaló bien.
- El navegador le cambia la fecha al ZIP unos segundos después de terminar. Por eso una descarga se reconoce por su nombre y tamaño, no por su fecha, y Soloist solo se cierra justo antes de reemplazarlo.
- «Pegar» lee el portapapeles desde Rust, así que la clave no pasa por la página ni sale ningún permiso.
- Soloist no avisa que una clave está mal hasta conectar la cuenta. Por eso la pantalla dice «Abriendo Soloist…» y no «Comprobando la clave…»; si Spotify la rechaza, se vuelve a esa pantalla.
- Tras pegar la clave pasan unos 10 s hasta «Conecta tu Spotify»: es lo que la radio espera por una sesión guardada.
- La forma manual quedó solo en la pantalla de descarga, que es donde hace falta.
- Recién conectada la cuenta, Soloist puede tardar más de 8 s con la primera playlist. Las que no responden se piden otra vez al final.
- La primera estación suena sola aunque la persona pulse «Ir a la radio» antes de que se lean todas las playlists.
- Una página no sabe que su ventana está oculta: es Rust quien deja de mirar Descargas.

## Cómo se prueba
- Pruebas automáticas: elegir el ZIP correcto, no tocar `data` ni `cache`, rechazar otra firma, ignorar un ZIP idéntico y elegir la pantalla según lo que falta.
- En la app, con la copia de prueba (`SPYRAL_TEST_SOLOIST_HOME` y `SPYRAL_TEST_CREDENTIAL`), sin tocar el Soloist ni la clave reales.
- `cargo test`, `cargo clippy -- -D warnings` y `npm run build`.
- Falta una persona real que lo haga desde cero: lo ideal es un amigo con Premium, sin ayuda.

/** What Spyral uses and what it never takes, shown in Configuración. Keep in step with src-tauri/terms.txt. */
export const USES: readonly string[] = [
  "Tus ajustes, tus estaciones y los nombres y canciones de tus playlists, guardados solo en esta PC (%APPDATA%\\com.spyral.app), y las portadas en %LOCALAPPDATA%\\com.spyral.app.",
  "Tu clave de Soloist y, si conectas Me gusta, el permiso de Spotify, en el Administrador de credenciales de Windows.",
  "De Spotify: qué suena, para mostrarlo con su portada. Si conectas Me gusta, también el nombre de tu cuenta, si cada canción está en tus Me gusta y guardar la que suena cuando pulsas Q.",
];

export const NEVER: readonly string[] = [
  "Tu contraseña ni tu correo: inicias sesión en las páginas de Spotify, no en Spyral.",
  "Lo que escribes: Spyral solo reacciona a sus propias teclas y no guarda ninguna.",
  "Tus archivos, tus otras playlists ni tu historial.",
  "Nada sale hacia el autor ni hacia terceros: sin servidor, cuentas, estadísticas ni publicidad. Solo se habla con Spotify.",
];

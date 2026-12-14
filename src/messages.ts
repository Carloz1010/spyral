import type { Failure, Refresh } from "./radio";

interface Message {
  title: string;
  help: string;
  canRetry: boolean;
}

/** What the main window says beside «Actualizar» when it is over. */
export const refreshResults = {
  done: "✓ Playlists al día",
  failed: "No se pudieron actualizar",
};

/** Short, for the strip. */
export const refreshMessages: Record<Refresh, string> = {
  idle: "Actualizar",
  running: "Actualizando…",
  done: "Playlists al día",
  failed: "No se pudo",
};

export const failureMessages: Record<Failure, Message> = {
  badStations: {
    title: "No pude leer stations.json",
    help: "Revisa que el archivo tenga estaciones con nombre y playlist, y vuelve a abrir la app.",
    canRetry: false,
  },
  notInstalled: {
    title: "Falta Soloist",
    help: "Descárgalo de la página oficial de Spotify para desarrolladores y descomprímelo en la carpeta Soloist de tu usuario.",
    canRetry: true,
  },
  noKey: {
    title: "Falta la clave de Soloist",
    help: "Guárdala en el Administrador de credenciales de Windows como radio-escritorio/soloist.",
    canRetry: true,
  },
  keyRejected: {
    title: "Spotify rechazó la clave",
    help: "Genera una nueva en la página de Spotify para desarrolladores y reemplázala en el Administrador de credenciales.",
    canRetry: true,
  },
  expired: {
    title: "Esta versión de Soloist caducó",
    help: "Descarga la versión nueva de la página oficial de Spotify y reemplaza soloist.exe.",
    canRetry: true,
  },
  closed: {
    title: "Soloist se cerró",
    help: "Es el programa que reproduce la música. Pulsa Reintentar para abrirlo de nuevo.",
    canRetry: true,
  },
  notResponding: {
    title: "Soloist no responde",
    help: "Pulsa Reintentar para abrirlo de nuevo.",
    canRetry: true,
  },
  noInternet: {
    title: "Sin internet",
    help: "La radio volverá sola cuando regrese la conexión.",
    canRetry: true,
  },
  noSession: {
    title: "Falta conectar tu cuenta",
    help: "Abre Spotify en esta PC, toca el ícono de dispositivos y elige «Spyral». La app seguirá sola.",
    canRetry: false,
  },
};

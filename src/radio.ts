// Mirrors the Snapshot sent by src-tauri/src/radio.rs.
import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";

export type Failure =
  | "badStations"
  | "notInstalled"
  | "noKey"
  | "keyRejected"
  | "expired"
  | "closed"
  | "notResponding"
  | "noInternet"
  | "noSession";

export interface Track {
  uri: string;
  name: string;
  artist: string;
  cover: string | null;
  duration_ms: number;
}

export interface Station {
  name: string;
  uri: string;
  available: boolean;
}

/** The update of the playlists asked for by the person. */
export type Refresh = "idle" | "running" | "done" | "failed";

export interface Snapshot {
  status: "preparing" | "off" | "tuning" | "on" | "failed" | "pairing";
  failure: Failure | null;
  stations: Station[];
  current: number | null;
  /** The volume the person chose, from 0 to 100. */
  volume: number;
  /** The last station heard, even with the radio off. */
  last: number | null;
  track: Track | null;
  refresh: Refresh;
  daysLeft: number | null;
}

/** Mirrors the View sent by src-tauri/src/selector.rs. */
export interface SelectorView {
  status: Snapshot["status"];
  failure: Failure | null;
  stations: Station[];
  center: number;
  selected: boolean;
  /** The station being heard or tuned. */
  current: number | null;
  /** Stations play while going through them, without letting go of the key. */
  live: boolean;
  refresh: Refresh;
  volume: number;
  track: Track | null;
}

export const radioState = () => invoke<Snapshot>("radio_state");
export const tune = (station: number) => invoke<void>("tune", { station });
export const turnOff = () => invoke<void>("turn_off");
export const setVolume = (volume: number) => invoke<void>("set_volume", { volume });
export const onAir = (station: number) => invoke<Track | null>("on_air", { station });
export const position = (station: number) => invoke<number | null>("position", { station });
export const refresh = () => invoke<void>("refresh");
export const retry = () => invoke<void>("retry");
export const openInSpotify = () => invoke<void>("open_in_spotify");

/** Calls `onChange` now and every time the radio changes. Returns how to stop listening. */
export function watchRadio(onChange: (snapshot: Snapshot) => void): () => void {
  let stopped = false;
  const unlisten = listen<Snapshot>("radio-state", (event) => {
    if (!stopped) onChange(event.payload);
  });
  // Ask for the current state only after listening, so no change is missed.
  void unlisten
    .then(radioState)
    .then((snapshot) => {
      if (!stopped) onChange(snapshot);
    });
  return () => {
    stopped = true;
    void unlisten.then((stop) => stop());
  };
}

/** Calls `onChange` every time the strip changes. Returns how to stop listening. */
export function watchSelector(
  onChange: (view: SelectorView) => void,
): () => void {
  const unlisten = listen<SelectorView>("selector", (event) =>
    onChange(event.payload),
  );
  return () => {
    void unlisten.then((stop) => stop());
  };
}

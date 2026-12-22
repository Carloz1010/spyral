// Mirrors the SettingsView and the commands of src-tauri/src/main.rs.
import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";

export interface Settings {
  key: string;
  volumeStep: number;
  volumeSteps: number[];
  autostart: boolean;
  deviceName: string;
  /** The app the person created in Spotify's dashboard; empty until then. */
  clientId: string;
  /** Stations play while the person goes through them in the strip. */
  liveTuning: boolean;
  /** Like "0.1.0-beta". */
  version: string;
}

export const getSettings = () => invoke<Settings>("get_settings");
export const setSelectorKey = (key: string) =>
  invoke<void>("set_selector_key", { key });
export const setVolumeStep = (step: number) =>
  invoke<void>("set_volume_step", { step });
export const setLiveTuning = (on: boolean) =>
  invoke<void>("set_live_tuning", { on });
export const setAutostart = (on: boolean) =>
  invoke<void>("set_autostart", { on });
export const setClientId = (clientId: string) =>
  invoke<void>("set_client_id", { clientId });
export const openDashboard = () =>
  invoke<void>("open_spotify_page", {
    url: "https://developer.spotify.com/dashboard",
  });
export const pairAccount = (start: boolean) =>
  invoke<void>("pair_account", { start });

/** Calls `onChange` now and every time the settings change elsewhere, such as the tray menu. */
export function watchSettings(onChange: (settings: Settings) => void): () => void {
  let stopped = false;
  const load = () =>
    void getSettings().then((settings) => {
      if (!stopped) onChange(settings);
    });
  const unlisten = listen("settings-changed", load);
  void unlisten.then(load);
  return () => {
    stopped = true;
    void unlisten.then((stop) => stop());
  };
}

/** The name the settings use for a key pressed in the window, or null if it cannot be used. */
export function selectorKeyName(event: KeyboardEvent): string | null {
  if (event.altKey || event.ctrlKey || event.shiftKey || event.metaKey) return null;
  if (event.key === "Tab") return "Tab";
  return /^F([1-9]|1[0-2])$/.test(event.key) ? event.key : null;
}

/** The user agreement and privacy policy, in the browser. */
export const openTerms = () =>
  invoke<void>("open_spotify_page", {
    url: "https://github.com/Carloz1010/spyral/blob/main/src-tauri/terms.txt",
  });

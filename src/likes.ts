// Liked Songs through the official Spotify Web API. Soloist cannot save songs.
// Guide: https://developer.spotify.com/documentation/web-api/tutorials/code-pkce-flow
// Saving: https://developer.spotify.com/documentation/web-api/reference/save-library-items
// The permission is kept by src-tauri/src/login.rs in Windows' Credential Manager. Tokens are
// never written to the console or to files.
import { invoke } from "@tauri-apps/api/core";
import { getSettings } from "./settingsApi";

const ACCOUNTS = "https://accounts.spotify.com";
const API = "https://api.spotify.com/v1";
const SCOPES = "user-library-read user-library-modify";
/** A little before Spotify's hour, so a token never expires halfway. */
const EARLY_MS = 60_000;

/** What happened with a "Me gusta". */
export type LikeStatus =
  | "saved"
  | "already"
  | "noSong"
  | "notConnected"
  | "expired"
  | "notAllowed"
  | "offline"
  | "failed";

class SpotifyError extends Error {
  constructor(readonly status: LikeStatus) {
    super(status);
  }
}

interface TokenAnswer {
  access_token: string;
  expires_in: number;
  refresh_token?: string;
}

let access: { token: string; until: number } | null = null;

function randomText(length: number): string {
  const letters =
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  const bytes = crypto.getRandomValues(new Uint8Array(length));
  return Array.from(bytes, (byte) => letters[byte % letters.length]).join("");
}

async function challengeFor(verifier: string): Promise<string> {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(verifier),
  );
  return btoa(String.fromCharCode(...new Uint8Array(digest)))
    .replace(/=+$/, "")
    .replace(/\+/g, "-")
    .replace(/\//g, "_");
}

async function clientId(): Promise<string> {
  const id = (await getSettings()).clientId;
  if (!id) throw new SpotifyError("notConnected");
  return id;
}

/** Calls fetch, turning "no internet" into a status the person understands. */
async function send(url: string, init: RequestInit): Promise<Response> {
  try {
    return await fetch(url, init);
  } catch {
    throw new SpotifyError("offline");
  }
}

async function askToken(
  body: Record<string, string>,
  refused: LikeStatus,
): Promise<TokenAnswer> {
  const answer = await send(`${ACCOUNTS}/api/token`, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams(body),
  });
  // A refused permission: for a saved one, 180 days passed or the person removed Spyral.
  if (answer.status === 400) throw new SpotifyError(refused);
  if (!answer.ok) throw new SpotifyError("failed");
  const token = (await answer.json()) as TokenAnswer;
  access = {
    token: token.access_token,
    until: Date.now() + token.expires_in * 1000 - EARLY_MS,
  };
  // Spotify sometimes sends a new one; then the old one stops working.
  if (token.refresh_token) {
    await invoke("save_spotify_token", { token: token.refresh_token });
  }
  return token;
}

async function accessToken(): Promise<string> {
  if (access && Date.now() < access.until) return access.token;
  const saved = await invoke<string | null>("spotify_token");
  if (!saved) throw new SpotifyError("notConnected");
  const id = await clientId();
  return (
    await askToken(
      {
        grant_type: "refresh_token",
        refresh_token: saved,
        client_id: id,
      },
      "expired",
    )
  ).access_token;
}

async function api(path: string, method = "GET"): Promise<Response> {
  const token = await accessToken();
  const answer = await send(`${API}${path}`, {
    method,
    headers: { Authorization: `Bearer ${token}` },
  });
  if (answer.status === 401) {
    access = null;
    throw new SpotifyError("expired");
  }
  // In Spotify's Personal tier, only the people added to the app may use it.
  if (answer.status === 403) throw new SpotifyError("notAllowed");
  if (!answer.ok) throw new SpotifyError("failed");
  return answer;
}

function statusOf(error: unknown): LikeStatus {
  return error instanceof SpotifyError ? error.status : "failed";
}

/**
 * Opens Spotify's page in the browser and waits for the person to accept.
 * Returns the name of the account, or the reason it did not work.
 */
export async function connect(): Promise<string | LikeStatus> {
  try {
    const id = await clientId();
    const verifier = randomText(64);
    const state = randomText(16);
    const port = await invoke<number>("login_port");
    const redirect = `http://127.0.0.1:${port}/callback`;
    const url = `${ACCOUNTS}/authorize?${new URLSearchParams({
      client_id: id,
      response_type: "code",
      redirect_uri: redirect,
      state,
      scope: SCOPES,
      code_challenge_method: "S256",
      code_challenge: await challengeFor(verifier),
    })}`;
    await invoke("open_spotify_page", { url });
    const answer = new URLSearchParams(await invoke<string>("login_wait"));
    const code = answer.get("code");
    if (answer.get("state") !== state || !code) return "failed";
    await askToken(
      {
        grant_type: "authorization_code",
        code,
        redirect_uri: redirect,
        client_id: id,
        code_verifier: verifier,
      },
      "failed",
    );
    return (await accountName()) ?? "failed";
  } catch (error) {
    return statusOf(error);
  }
}

/** The name of the connected account, or null if there is none or it does not answer. */
export async function accountName(): Promise<string | null> {
  try {
    const me = (await (await api("/me")).json()) as {
      display_name: string | null;
      id: string;
    };
    return me.display_name || me.id;
  } catch {
    return null;
  }
}

export async function disconnect(): Promise<void> {
  access = null;
  await invoke("forget_spotify_token");
}

/** Whether a song is already in Liked Songs; null if it cannot be known now. */
export async function isLiked(uri: string): Promise<boolean | null> {
  try {
    return await isLikedOrThrow(uri);
  } catch {
    return null;
  }
}

/** Saves a song in Liked Songs. A song already there is left as it is. */
export async function like(uri: string): Promise<LikeStatus> {
  try {
    if (await isLikedOrThrow(uri)) return "already";
    await api(`/me/library?${new URLSearchParams({ uris: uri })}`, "PUT");
    return "saved";
  } catch (error) {
    return statusOf(error);
  }
}

async function isLikedOrThrow(uri: string): Promise<boolean> {
  const answer = await api(
    `/me/library/contains?${new URLSearchParams({ uris: uri })}`,
  );
  const [liked] = (await answer.json()) as boolean[];
  return liked === true;
}

/** Short, for the strip, where there is little room. */
export const likeShortMessages: Record<LikeStatus, string> = {
  saved: "♥ Guardada",
  already: "♥ Ya la tienes",
  noSong: "Nada suena",
  notConnected: "Falta conectar",
  expired: "Reconecta",
  notAllowed: "Sin permiso",
  offline: "Sin internet",
  failed: "No se pudo",
};

/** What the main window says about each status. */
export const likeMessages: Record<LikeStatus, string> = {
  saved: "Guardada en Me gusta",
  already: "Ya está en tus Me gusta",
  noSong: "No suena ninguna canción",
  notConnected: "Conecta Me gusta en Configuración",
  expired: "Vuelve a conectar Me gusta en Configuración",
  notAllowed: "Tu cuenta no está en la app de Spotify",
  offline: "Sin internet",
  failed: "Spotify no respondió",
};

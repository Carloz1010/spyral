import { useEffect, useState } from "react";

// Soloist does not give the picture of a playlist. This public Spotify service does, without a
// key: https://developer.spotify.com/documentation/embeds/reference/oembed
const SERVICE = "https://open.spotify.com/oembed?url=";

const CHECK_MS = 60_000;
const A_DAY_MS = 24 * 60 * 60_000;
const STORAGE_KEY = "playlist-covers";
/** When each station was last asked for, shared by both windows and kept between launches. */
const ASKED_KEY = "playlist-covers-asked";
/** When Spotify says too many questions were sent, nothing is asked for this long. */
const BUSY_KEY = "playlist-covers-busy-until";
const BUSY_MS = 10 * 60_000;
/** Sent to this window when a picture changes. */
const CHANGED = "playlist-covers-changed";

/** The last known pictures, kept between one day and the next. */
let covers = readSaved();


// The other window of the app found a new picture.
window.addEventListener("storage", (event) => {
  if (event.key !== STORAGE_KEY) return;
  covers = readSaved();
  window.dispatchEvent(new Event(CHANGED));
});

/** Without a picture it asks every minute; with one, every day, in case it changed. */
function lookForCover(uri: string): void {
  const wait = covers.has(uri) ? A_DAY_MS : CHECK_MS;
  const askedAt = readAsked();
  if (Date.now() - (askedAt.get(uri) ?? -Infinity) < wait) return;
  if (Date.now() < Number(localStorage.getItem(BUSY_KEY))) return;
  askedAt.set(uri, Date.now());
  localStorage.setItem(ASKED_KEY, JSON.stringify([...askedAt]));
  // The station keeps the picture it had, or its own icon.
  requestCover(uri).catch(() => undefined);
}

/** Fails without internet, and also when the playlist is private. */
async function requestCover(uri: string): Promise<void> {
  const id = uri.split(":").at(-1) ?? "";
  const page = `https://open.spotify.com/playlist/${id}`;
  const response = await fetch(SERVICE + encodeURIComponent(page));
  if (response.status === 429) {
    localStorage.setItem(BUSY_KEY, String(Date.now() + BUSY_MS));
    return;
  }
  const data: unknown = await response.json();
  if (
    typeof data !== "object" ||
    data === null ||
    !("thumbnail_url" in data) ||
    typeof data.thumbnail_url !== "string" ||
    covers.get(uri) === data.thumbnail_url
  ) {
    return;
  }
  covers.set(uri, data.thumbnail_url);
  localStorage.setItem(STORAGE_KEY, JSON.stringify([...covers]));
  // Downloaded beforehand, so the strip already has it when it opens.
  new Image().src = data.thumbnail_url;
  window.dispatchEvent(new Event(CHANGED));
}

function readSaved(): Map<string, string> {
  try {
    const saved: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? "[]");
    return new Map(Array.isArray(saved) ? saved.filter(isCover) : []);
  } catch {
    // Damaged: they are asked for again.
    return new Map();
  }
}

function readAsked(): Map<string, number> {
  try {
    const saved: unknown = JSON.parse(localStorage.getItem(ASKED_KEY) ?? "[]");
    return new Map(Array.isArray(saved) ? saved.filter(isAsked) : []);
  } catch {
    return new Map();
  }
}

function isAsked(entry: unknown): entry is [string, number] {
  return (
    Array.isArray(entry) &&
    entry.length === 2 &&
    typeof entry[0] === "string" &&
    typeof entry[1] === "number"
  );
}

function isCover(entry: unknown): entry is [string, string] {
  return (
    Array.isArray(entry) &&
    entry.length === 2 &&
    entry.every((part) => typeof part === "string")
  );
}

/**
 * The name Spotify shows for a playlist, asked when the person pastes its link. Also keeps its
 * picture. `null` without internet or when the playlist is private.
 */
export async function playlistName(uri: string): Promise<string | null> {
  try {
    const id = uri.split(":").at(-1) ?? "";
    const page = `https://open.spotify.com/playlist/${id}`;
    const response = await fetch(SERVICE + encodeURIComponent(page));
    if (!response.ok) return null;
    const data: unknown = await response.json();
    if (typeof data !== "object" || data === null) return null;
    if ("thumbnail_url" in data && typeof data.thumbnail_url === "string") {
      covers.set(uri, data.thumbnail_url);
      localStorage.setItem(STORAGE_KEY, JSON.stringify([...covers]));
      window.dispatchEvent(new Event(CHANGED));
    }
    return "title" in data && typeof data.title === "string" && data.title.trim()
      ? data.title.trim()
      : null;
  } catch {
    return null;
  }
}

export function preloadCovers(uris: string[]): void {
  for (const uri of uris) {
    const cover = covers.get(uri);
    if (cover) new Image().src = cover;
    lookForCover(uri);
  }
}

/** Asks again for all the pictures now. */
export function refreshCovers(): void {
  const uris = [...readAsked().keys()];
  localStorage.removeItem(ASKED_KEY);
  uris.forEach(lookForCover);
}

/** The picture of a playlist, or `null` while there is none. */
export function usePlaylistCover(uri: string): string | null {
  // The value is read from `covers`; this only asks React to draw again.
  const [, redraw] = useState(0);
  useEffect(() => {
    const onChange = () => redraw((times) => times + 1);
    window.addEventListener(CHANGED, onChange);
    lookForCover(uri);
    const timer = setInterval(() => lookForCover(uri), CHECK_MS);
    return () => {
      window.removeEventListener(CHANGED, onChange);
      clearInterval(timer);
    };
  }, [uri]);
  return covers.get(uri) ?? null;
}

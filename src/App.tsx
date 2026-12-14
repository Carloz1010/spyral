import { emit, listen } from "@tauri-apps/api/event";
import { useCallback, useEffect, useRef, useState } from "react";
import { isLiked, like, likeMessages } from "./likes";
import { failureMessages, refreshMessages } from "./messages";
import { refreshCovers, usePlaylistCover } from "./playlistCover";
import {
  openInSpotify,
  openSettings,
  refresh,
  retry,
  type Snapshot,
  type Station,
  type Track,
  tune,
  turnOff,
  watchRadio,
} from "./radio";
import appLogo from "./assets/spyral-logo.svg";
import { needsSetup, SoloistSetup } from "./SoloistSetup";
import { SpotifyImage } from "./SpotifyImage";
import { SpotifyLogo } from "./SpotifyLogo";
import { StationIcon } from "./StationIcon";
import { stationLooks } from "./stationLooks";

const EXPIRY_WARNING_DAYS = 14;
/** How long the answer to a "Me gusta" stays on screen. */
const LIKE_MESSAGE_MS = 4_000;

/** Whether the song is in Liked Songs, and what the last "Me gusta" answered. */
interface Heart {
  uri: string | null;
  liked: boolean;
  message: string | null;
}

export function App() {
  const [radio, setRadio] = useState<Snapshot | null>(null);
  useEffect(() => watchRadio(setRadio), []);

  const [heart, setHeart] = useState<Heart>({
    uri: null,
    liked: false,
    message: null,
  });
  const trackUri = radio?.track?.uri ?? null;
  const heardUri = useRef<string | null>(null);
  heardUri.current = trackUri;

  // Every answer about a song goes to all windows: the strip shows the same heart.
  useEffect(() => {
    const unlisten = listen<LikeState>("like-state", (event) => {
      const { uri, liked } = event.payload;
      if (uri === heardUri.current) setHeart((now) => ({ ...now, uri, liked }));
    });
    return () => {
      void unlisten.then((stop) => stop());
    };
  }, []);

  // The song may have been liked or removed in the Spotify app meanwhile, so Spyral asks again
  // when the song changes, when the person comes back to this window and when the strip asks.
  useEffect(() => {
    if (trackUri) void checkLiked(trackUri);
  }, [trackUri]);
  useEffect(() => {
    const again = () => {
      if (heardUri.current && document.visibilityState === "visible") {
        void checkLiked(heardUri.current);
      }
    };
    window.addEventListener("focus", again);
    document.addEventListener("visibilitychange", again);
    const unlisten = listen<{ uri: string }>("like-check", (event) => {
      void checkLiked(event.payload.uri);
    });
    return () => {
      window.removeEventListener("focus", again);
      document.removeEventListener("visibilitychange", again);
      void unlisten.then((stop) => stop());
    };
  }, []);
  useEffect(() => {
    if (!heart.message) return;
    const timer = setTimeout(
      () => setHeart((now) => ({ ...now, message: null })),
      LIKE_MESSAGE_MS,
    );
    return () => clearTimeout(timer);
  }, [heart.message]);

  // The strip's Q and the heart button end here: this window is the one that talks to Spotify.
  const likeSong = useCallback(async (uri: string) => {
    const status = await like(uri);
    void emit("like-status", { uri, status });
    const liked = status === "saved" || status === "already";
    if (liked) void emit("like-state", { uri, liked });
    setHeart((now) => ({
      uri,
      liked: liked || (now.uri === uri && now.liked),
      message: likeMessages[status],
    }));
  }, []);
  useEffect(() => {
    const unlisten = listen<Track>("like-request", (event) => {
      void likeSong(event.payload.uri);
    });
    return () => {
      void unlisten.then((stop) => stop());
    };
  }, [likeSong]);

  const isRefreshing = radio?.refresh === "running";
  useEffect(() => {
    if (isRefreshing) refreshCovers();
  }, [isRefreshing]);

  if (!radio) return null;
  if (needsSetup(radio.failure)) return <SoloistSetup failure={radio.failure} />;

  const busy = !["off", "tuning", "on"].includes(radio.status);
  const isOn = radio.status === "on" || radio.status === "tuning";
  const expiresSoon =
    radio.daysLeft !== null && radio.daysLeft <= EXPIRY_WARNING_DAYS;

  return (
    <main>
      <section className="display" aria-live="polite">
        <p className="brand">
          <img src={appLogo} alt="" />
          Spyral <span className="beta">Beta</span>
        </p>
        <div className="display-body">
        <Display radio={radio} />
        {heart.message && (
          <p className="like-message" role="status">
            {heart.message}
          </p>
        )}
        <p className="attribution">
          <SpotifyLogo />
          {radio.track && (
            <HeartButton
              liked={heart.uri === radio.track.uri && heart.liked}
              onClick={() => {
                if (radio.track) void likeSong(radio.track.uri);
              }}
            />
          )}
          {radio.track && (
            <button
              type="button"
              className="link"
              onClick={() => void openInSpotify()}
            >
              Abrir Spotify
            </button>
          )}
        </p>
        </div>
      </section>

      <div className="actions">
        <button
          type="button"
          className="power"
          disabled={!isOn}
          onClick={() => void turnOff()}
        >
          Apagar radio
        </button>
        <button
          type="button"
          className="power"
          title="Lee de nuevo tus playlists de Spotify"
          disabled={busy || isRefreshing}
          onClick={() => void refresh()}
        >
          {refreshMessages[radio.refresh]}
        </button>
        <button
          type="button"
          className="power settings-button"
          title="Configuración"
          aria-label="Configuración"
          onClick={() => void openSettings()}
        >
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M4 7h10M18 7h2M4 17h4M12 17h8" />
            <circle cx="16" cy="7" r="2" />
            <circle cx="10" cy="17" r="2" />
          </svg>
        </button>
      </div>

      <nav className="stations" aria-label="Estaciones">
        {radio.stations.map((station, index) => (
          <button
            key={index}
            type="button"
            className="station"
            title={station.name}
            aria-pressed={isOn && radio.current === index}
            disabled={busy || !station.available}
            onClick={() => void tune(index)}
          >
            <StationPicture station={station} index={index} />
            <span>
              {station.name}
              {!busy && !station.available && <small>No disponible</small>}
            </span>
          </button>
        ))}
      </nav>

      {expiresSoon && (
        <p className="notice">
          Soloist caduca en {radio.daysLeft} días. Descarga pronto la versión
          nueva.
        </p>
      )}
    </main>
  );
}

/** Whether a song is in Liked Songs, as Spotify answered. */
interface LikeState {
  uri: string;
  liked: boolean;
}

/** Asks Spotify and tells every window. Says nothing if Spotify cannot answer now. */
async function checkLiked(uri: string): Promise<void> {
  const liked = await isLiked(uri);
  if (liked !== null) await emit("like-state", { uri, liked });
}

function HeartButton({ liked, onClick }: { liked: boolean; onClick: () => void }) {
  return (
    <button
      type="button"
      className={liked ? "heart liked" : "heart"}
      title={liked ? "Ya está en tus Me gusta" : "Guardar en Me gusta"}
      aria-label={liked ? "Ya está en tus Me gusta" : "Guardar en Me gusta"}
      aria-pressed={liked}
      onClick={onClick}
    >
      <svg viewBox="0 0 24 24" aria-hidden="true">
        <path d="M12 20.5s-7.5-4.6-9.3-9.2C1.4 8 3.4 4.5 7 4.5c2 0 3.6 1.1 5 2.9 1.4-1.8 3-2.9 5-2.9 3.6 0 5.6 3.5 4.3 6.8-1.8 4.6-9.3 9.2-9.3 9.2z" />
      </svg>
    </button>
  );
}

function StationPicture({ station, index }: { station: Station; index: number }) {
  const cover = usePlaylistCover(station.uri);
  const look = stationLooks[index % stationLooks.length];
  return (
    <SpotifyImage src={cover} alt="">
      <span
        className="own-picture"
        style={{ background: look?.background, color: look?.ink }}
      >
        <StationIcon index={index} />
      </span>
    </SpotifyImage>
  );
}

function Display({ radio }: { radio: Snapshot }) {
  if (radio.failure) {
    const message = failureMessages[radio.failure];
    return (
      <div className="message" role="alert">
        <h1>{message.title}</h1>
        <p>{message.help}</p>
        {message.canRetry && (
          <button type="button" className="link" onClick={() => void retry()}>
            Reintentar
          </button>
        )}
      </div>
    );
  }
  if (radio.track) return <NowPlaying track={radio.track} />;

  const texts = {
    preparing: "Preparando la radio…",
    tuning:
      radio.refresh === "running"
        ? "Actualizando playlists…"
        : "Sintonizando…",
    off: "Radio apagada",
    on: "",
    failed: "",
    pairing: "Cambiando de cuenta…",
  };
  // Only the first time, when no playlist is saved yet.
  const count = radio.stations.length;
  const ready = radio.stations.filter((station) => station.available).length;
  return (
    <div className="message">
      <img className="app-logo" src={appLogo} alt="Spyral" />
      <span className="beta">Beta</span>
      <h1>{texts[radio.status]}</h1>
      {radio.status === "preparing" && ready < count && (
        <p>
          Leyendo tus playlists: {ready} de {count}. Solo tarda la primera vez.
        </p>
      )}
      {radio.status === "off" && <p>Elige una estación.</p>}
      {radio.status === "pairing" && (
        <p>Elige «Spyral» en la app de Spotify de la otra cuenta.</p>
      )}
    </div>
  );
}

function NowPlaying({ track }: { track: Track }) {
  return (
    <>
      <SpotifyImage
        className="cover"
        src={track.cover}
        alt={`Portada de ${track.name}`}
      >
        <div className="cover no-picture">Portada no disponible</div>
      </SpotifyImage>
      <h1 className="song" title={track.name}>
        {track.name}
      </h1>
      <p className="artist" title={track.artist}>
        {track.artist}
      </p>
    </>
  );
}

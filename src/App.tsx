import { emit, listen } from "@tauri-apps/api/event";
import { useCallback, useEffect, useRef, useState } from "react";
import { isLiked, like, likeMessages } from "./likes";
import { failureMessages, refreshResults } from "./messages";
import { refreshCovers, usePlaylistCover } from "./playlistCover";
import {
  openInSpotify,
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
import { Settings } from "./Settings";
import {
  firstToPlay,
  type Flow,
  needsSetup,
  nextFlow,
  NO_SETUP,
} from "./setupFlow";
import { SoloistSetup } from "./SoloistSetup";
import { StationEditor } from "./StationEditor";
import { SongProgress, StationPreview, VolumeControl } from "./RadioExtras";
import { OnAir, Swirl } from "./Swirl";
import { TitleBar } from "./TitleBar";
import { SpotifyImage } from "./SpotifyImage";
import { SpotifyLogo } from "./SpotifyLogo";
import { StationIcon } from "./StationIcon";
import { stationLooks } from "./stationLooks";

const EXPIRY_WARNING_DAYS = 14;
/** How long the answer to a "Me gusta" stays on screen. */
const LIKE_MESSAGE_MS = 4_000;
/** A song name with more letters than this is written smaller, to be read whole. */
const LONG_TITLE = 28;

/** Whether the song is in Liked Songs, and what the last "Me gusta" answered. */
interface Heart {
  uri: string | null;
  liked: boolean;
  message: string | null;
}

/** What the main window shows: the radio, the settings or the station editor. */
type View = "radio" | "settings" | "stations";

export function App() {
  const [radio, setRadio] = useState<Snapshot | null>(null);
  // The setup assistant follows the radio: every change may move it to another screen.
  const [setup, setSetup] = useState<Flow>(NO_SETUP);
  useEffect(
    () =>
      watchRadio((snapshot) => {
        setRadio(snapshot);
        setSetup((now) => nextFlow(now, snapshot));
      }),
    [],
  );

  // The first time, the assistant ends with a station playing. It lives here because the person
  // may leave the last screen while the playlists are still being read.
  const startsFirst = useRef(false);
  useEffect(() => {
    if (setup.screen === "done") startsFirst.current = true;
    const first = radio && startsFirst.current ? firstToPlay(radio) : null;
    if (first === null) return;
    startsFirst.current = false;
    void tune(first);
  }, [setup.screen, radio]);

  // The tray menu says which view to open; the buttons switch inside the window.
  const [view, setView] = useState<View>("radio");
  useEffect(() => {
    const unlisten = listen<View>("main-view", (event) => setView(event.payload));
    return () => {
      void unlisten.then((stop) => stop());
    };
  }, []);
  const openSettings = useCallback(() => setView("settings"), []);
  const backToRadio = useCallback(() => setView("radio"), []);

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

  // The station under the mouse or the keyboard, to show what it plays.
  const [pointed, setPointed] = useState<number | null>(null);
  const isRefreshing = radio?.refresh === "running";
  useEffect(() => {
    if (isRefreshing) refreshCovers();
  }, [isRefreshing]);

  let content = null;
  if (view === "settings") {
    content = <Settings onBack={backToRadio} />;
  } else if (view === "stations" && radio) {
    content = <StationEditor radio={radio} onBack={backToRadio} />;
  } else if (
    radio &&
    setup.screen &&
    (radio.failure === null || needsSetup(radio.failure))
  ) {
    content = (
      <SoloistSetup
        flow={setup}
        radio={radio}
        onBegin={() => setSetup((now) => ({ ...now, screen: "download" }))}
        onFinish={() => setSetup(NO_SETUP)}
        onSettings={openSettings}
      />
    );
  } else if (radio) {
    const busy = !["off", "tuning", "on"].includes(radio.status);
    const isOn = radio.status === "on" || radio.status === "tuning";
    const lastStation =
      radio.last === null ? null : (radio.stations[radio.last] ?? null);
    const expiresSoon =
      radio.daysLeft !== null && radio.daysLeft <= EXPIRY_WARNING_DAYS;
    content = (
      <main className="stage">
        <Swirl />
        <section className="hero" aria-live="polite">
          <HeroPicture radio={radio} />
          <div className="hero-info">
            <Display radio={radio} />
            {/* Everything in two rows, so all the stations fit below while a song plays. */}
            {isOn && (
              <div className="song-controls">
                <SongProgress radio={radio} />
                <VolumeControl volume={radio.volume} />
              </div>
            )}
            <p className="actions">
              {radio.track && (
                <>
                  <SpotifyLogo />
                  <HeartButton
                    liked={heart.uri === radio.track.uri && heart.liked}
                    onClick={() => {
                      if (radio.track) void likeSong(radio.track.uri);
                    }}
                  />
                  <button
                    type="button"
                    className="pill"
                    onClick={() => void openInSpotify()}
                  >
                    Abrir Spotify
                  </button>
                </>
              )}
              {isOn ? (
                <button type="button" className="pill" onClick={() => void turnOff()}>
                  Apagar
                </button>
              ) : (
                // Off: one click brings back the last station heard.
                lastStation &&
                radio.last !== null && (
                  <button
                    type="button"
                    className="pill primary"
                    disabled={busy || !lastStation.available}
                    onClick={() => {
                      if (radio.last !== null) void tune(radio.last);
                    }}
                  >
                    Encender · {lastStation.name}
                  </button>
                )
              )}
              <button
                type="button"
                className="pill"
                title="Lee de nuevo tus playlists de Spotify"
                disabled={busy || isRefreshing}
                onClick={() => void refresh()}
              >
                {radio.refresh === "running" ? "Actualizando…" : "Actualizar"}
              </button>
              {/* The result goes beside the button, which keeps its name. */}
              {(radio.refresh === "done" || radio.refresh === "failed") && (
                <span
                  className={`refresh-result ${radio.refresh}`}
                  role="status"
                >
                  {refreshResults[radio.refresh]}
                </span>
              )}
            </p>
            {heart.message && (
              <p className="like-message" role="status">
                {heart.message}
              </p>
            )}
            {radio.status === "off" && <VolumeControl volume={radio.volume} />}
          </div>
        </section>

        <div className="stations-title">
          <h2>Estaciones</h2>
          <StationPreview radio={radio} station={pointed} />
          <button
            type="button"
            className="edit-stations"
            disabled={busy}
            onClick={() => setView("stations")}
          >
            Editar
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
              onMouseEnter={() => setPointed(index)}
              onMouseLeave={() => setPointed(null)}
              onFocus={() => setPointed(index)}
              onBlur={() => setPointed(null)}
            >
              <StationPicture station={station} index={index} />
              <span className="station-name">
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

  return (
    <div className="window">
      <TitleBar onSettings={view === "radio" ? openSettings : undefined} />
      {/* A new view starts at the top. */}
      <div className="window-body" key={view}>
        {content}
      </div>
    </div>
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

/** While tuning, the picture of the station that is coming. */
function TuningPicture({ radio, index }: { radio: Snapshot; index: number }) {
  const station = radio.stations[index];
  const cover = usePlaylistCover(station?.uri ?? "");
  return (
    <SpotifyImage className="cover" src={cover} alt="">
      <div className="cover no-picture">
        <img className="app-logo" src={appLogo} alt="" />
      </div>
    </SpotifyImage>
  );
}

/** The cover of the song, or Spyral's logo while nothing plays. */
function HeroPicture({ radio }: { radio: Snapshot }) {
  if (!radio.track && radio.status === "tuning" && radio.current !== null) {
    return <TuningPicture radio={radio} index={radio.current} />;
  }
  if (!radio.track) {
    return (
      <div className="cover no-picture">
        <img className="app-logo" src={appLogo} alt="" />
      </div>
    );
  }
  return (
    <SpotifyImage
      className="cover"
      src={radio.track.cover}
      alt={`Portada de ${radio.track.name}`}
    >
      <div className="cover no-picture">Portada no disponible</div>
    </SpotifyImage>
  );
}

/** What the radio is doing, next to the picture. */
function Display({ radio }: { radio: Snapshot }) {
  if (radio.failure) {
    const message = failureMessages[radio.failure];
    return (
      <div className="hero-text" role="alert">
        <p className="on-air-label">Spyral</p>
        <h1>{message.title}</h1>
        <p className="hero-sub">{message.help}</p>
        {message.canRetry && (
          <button type="button" className="pill retry" onClick={() => void retry()}>
            Reintentar
          </button>
        )}
      </div>
    );
  }

  const station =
    radio.current === null ? null : (radio.stations[radio.current] ?? null);
  const onStation = station ? ` · ${station.name}` : "";
  if (radio.track) {
    const label =
      radio.status === "tuning"
        ? radio.refresh === "running"
          ? "Actualizando playlists…"
          : `Sintonizando${onStation}`
        : `Sonando${onStation}`;
    return (
      <div className="hero-text">
        <p className="on-air-label">
          <OnAir playing={radio.status === "on"} />
          {label}
        </p>
        <h1
          className={
            radio.track.name.length > LONG_TITLE ? "song-title long" : "song-title"
          }
          title={radio.track.name}
        >
          {radio.track.name}
        </h1>
        <p className="hero-sub" title={radio.track.artist}>
          {radio.track.artist}
        </p>
      </div>
    );
  }

  // Between two stations: the one coming is already named.
  if (radio.status === "tuning" && station && radio.refresh !== "running") {
    return (
      <div className="hero-text">
        <p className="on-air-label">
          <OnAir playing />
          Sintonizando…
        </p>
        <h1 className="song-title" title={station.name}>
          {station.name}
        </h1>
        <p className="hero-sub">Entrando en la canción que suena ahora.</p>
      </div>
    );
  }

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
    <div className="hero-text">
      <p className="on-air-label">
        <OnAir playing={false} />
        Spyral
      </p>
      <h1 className="song-title">{texts[radio.status]}</h1>
      {radio.status === "preparing" && ready < count && (
        <p className="hero-sub">
          Leyendo tus playlists: {ready} de {count}. Solo tarda la primera vez.
        </p>
      )}
      {radio.status === "off" && <p className="hero-sub">Elige una estación.</p>}
      {radio.status === "pairing" && (
        <p className="hero-sub">
          Elige «Spyral» en la app de Spotify de la otra cuenta.
        </p>
      )}
    </div>
  );
}

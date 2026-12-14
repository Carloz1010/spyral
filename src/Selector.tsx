import { emit, listen } from "@tauri-apps/api/event";
import { useEffect, useRef, useState } from "react";
import { type LikeStatus, likeShortMessages } from "./likes";
import { failureMessages, refreshMessages } from "./messages";
import { preloadCovers, usePlaylistCover } from "./playlistCover";
import {
  type Failure,
  radioState,
  type SelectorView,
  type Station,
  watchSelector,
} from "./radio";
import appLogo from "./assets/spyral-logo.svg";
import { SpotifyImage } from "./SpotifyImage";
import { SpotifyLogo } from "./SpotifyLogo";
import { StationIcon } from "./StationIcon";
import { OnAir } from "./Swirl";
import { stationLooks } from "./stationLooks";
import "./selector.css";

/** The strip at the top of the screen. Rust decides when it is visible and what is selected. */
export function Selector() {
  const [view, setView] = useState<SelectorView | null>(null);
  const [notice, setNotice] = useState<NoticeView | null>(null);
  useEffect(
    () =>
      watchSelector((next) => {
        setNotice(null);
        setView(next);
      }),
    [],
  );
  useEffect(() => {
    const unlisten = listen<NoticeView>("notice", (event) =>
      setNotice((now) => now ?? event.payload),
    );
    return () => {
      void unlisten.then((stop) => stop());
    };
  }, []);
  const liked = useLikeAnswer();
  const likedSongs = useLikedSongs(view?.track?.uri ?? null, view);
  const wheel = useWheel(view);
  useEffect(() => {
    void radioState().then((radio) =>
      preloadCovers(radio.stations.map((station) => station.uri)),
    );
  }, []);

  if (notice) return <ReadyNotice notice={notice} />;

  if (!view) return null;

  if (view.failure || view.status === "preparing" || view.status === "pairing") {
    return (
      <div className="strip">
        <h1>
          {view.failure
            ? failureMessages[view.failure].title
            : view.status === "pairing"
              ? "Cambiando de cuenta…"
              : "Preparando la radio…"}
        </h1>
      </div>
    );
  }

  const count = view.stations.length;
  const isOff = view.status === "off";

  return (
    <div className="strip">
      <div className="wheel">
        <span className="arrow">‹</span>
        <div
          className={wheel.still ? "reel still" : "reel"}
          style={{ width: `${reelWidth(count)}px` }}
        >
          {wheelOffsets(count).map((offset) => {
            const place = wheel.position + offset;
            const index = ((place % count) + count) % count;
            const station = view.stations[index];
            const edge = Math.abs(offset) > maxOffset(count);
            // The invisible ones wait half a step out, so a fading cover never reaches an arrow.
            const steps = edge ? maxOffset(count) + 0.5 : Math.abs(offset);
            // The selected tile is bigger, so the others step aside to keep the same gap.
            const aside = offset !== 0 && view.selected ? SELECTED_GAP_PX : 0;
            const x = Math.sign(offset) * (steps * SLOT_PX + aside);
            return (
              station && (
                <div
                  key={place}
                  className={edge ? "slot edge" : "slot"}
                  style={{ transform: `translateX(${x}px)` }}
                >
                  <Tile
                    index={index}
                    station={station}
                    selected={offset === 0 && view.selected}
                  />
                </div>
              )
            );
          })}
        </div>
        <span className="arrow">›</span>
      </div>

      <div className="rail">
        {view.stations.map((_, index) => (
          <span
            key={index}
            className={index === view.center ? "mark here" : "mark"}
          />
        ))}
      </div>

      {view.selected ? (
        <h1 key={view.center} className="playlist fade-in">
          {view.stations[view.center]?.name}
          <TuneState view={view} />
        </h1>
      ) : (
        <h1 className="fade-in">Radio apagada</h1>
      )}
      <div className="now">
        {view.track && (
          <SpotifyImage className="cover-small" src={view.track.cover} alt="">
            <span className="cover-small" />
          </SpotifyImage>
        )}
        {view.track && (
          <div key={view.track.uri} className="fade-in">
            <p className="song">{view.track.name}</p>
            <p>{view.track.artist}</p>
          </div>
        )}
        {/* Like the main window: empty, or filled once the song is in Liked Songs. */}
        {view.track && (
          <svg
            className={likedSongs[view.track.uri] ? "now-heart liked" : "now-heart"}
            viewBox="0 0 24 24"
            role="img"
            aria-label={
              likedSongs[view.track.uri] ? "En tus Me gusta" : "No está en tus Me gusta"
            }
          >
            <path d="M12 20.5s-7.5-4.6-9.3-9.2C1.4 8 3.4 4.5 7 4.5c2 0 3.6 1.1 5 2.9 1.4-1.8 3-2.9 5-2.9 3.6 0 5.6 3.5 4.3 6.8-1.8 4.6-9.3 9.2-9.3 9.2z" />
          </svg>
        )}
        {!view.selected && <p>Usa ← → para elegir una estación</p>}
        <SpotifyLogo />
      </div>
      <div className="hints">
        <span className="hint">
          <kbd>↑</kbd>
          <kbd>↓</kbd> Volumen
          <b className="level">{view.volume}</b>
          <span
            className="meter"
            role="meter"
            aria-label="Volumen"
            aria-valuenow={view.volume}
            aria-valuemin={0}
            aria-valuemax={100}
          >
            <span style={{ width: `${view.volume}%` }} />
          </span>
        </span>
        {!isOff && (
          <span className="hint">
            <kbd>A</kbd> Apagar
          </span>
        )}
        <span className="hint">
          <kbd>R</kbd>{" "}
          <StableLabel
            shown={refreshMessages[view.refresh]}
            all={Object.values(refreshMessages)}
          />
        </span>
        <span
          className={liked === "saved" || liked === "already" ? "hint liked" : "hint"}
        >
          <kbd>Q</kbd>{" "}
          <StableLabel
            shown={liked ? likeShortMessages[liked] : LIKE_LABEL}
            all={[LIKE_LABEL, ...Object.values(likeShortMessages)]}
          />
        </span>
      </div>
    </div>
  );
}

const LIKE_LABEL = "♥ Me gusta";

/** Whether the station in the center is already heard, coming, or only shown. */
function TuneState({ view }: { view: SelectorView }) {
  const here = view.current === view.center;
  if (here && view.status === "on") {
    return (
      <span className="tune-state on">
        <OnAir playing />
        Sonando
      </span>
    );
  }
  if (here && view.status === "tuning") {
    return (
      <span className="tune-state">
        <OnAir playing={false} />
        Sintonizando…
      </span>
    );
  }
  return (
    <span className="tune-state">
      {view.live ? "Detente para escuchar" : "Suelta la tecla para escuchar"}
    </span>
  );
}

/**
 * A text that changes without moving what is around it: it always takes the room of the longest
 * text it can show.
 */
function StableLabel({ shown, all }: { shown: string; all: string[] }) {
  return (
    <span className="stable-label">
      {[...new Set([shown, ...all])].map((text) => (
        <span key={text} className={text === shown ? undefined : "ghost"}>
          {text}
        </span>
      ))}
    </span>
  );
}

/** More than this between two updates of the strip means it was closed and opened again. */
const REOPENED_MS = 1_000;

/**
 * Which songs shown on the strip are in Liked Songs. Each time the strip opens, and for each new
 * song shown, it asks the main window, which talks to Spotify, so a song removed in the Spotify
 * app stops showing the heart.
 */
function useLikedSongs(
  uri: string | null,
  view: SelectorView | null,
): Record<string, boolean> {
  const [liked, setLiked] = useState<Record<string, boolean>>({});
  const lastView = useRef(0);
  const asked = useRef<string | null>(null);

  useEffect(() => {
    const unlisten = listen<{ uri: string; liked: boolean }>(
      "like-state",
      (event) =>
        setLiked((now) => ({ ...now, [event.payload.uri]: event.payload.liked })),
    );
    return () => {
      void unlisten.then((stop) => stop());
    };
  }, []);

  useEffect(() => {
    if (!view) return;
    const now = Date.now();
    const reopened = now - lastView.current > REOPENED_MS;
    lastView.current = now;
    if (reopened) {
      setLiked({});
      asked.current = null;
    }
    if (uri && uri !== asked.current) {
      asked.current = uri;
      void emit("like-check", { uri });
    }
  }, [view, uri]);

  return liked;
}

/** How long the answer to Q stays on the strip. */
const LIKE_ANSWER_MS = 3_000;

/** The last answer to Q, while it is recent. */
function useLikeAnswer(): LikeStatus | null {
  const [answer, setAnswer] = useState<LikeStatus | null>(null);
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const unlisten = listen<{ status: LikeStatus }>("like-status", (event) => {
      setAnswer(event.payload.status);
      clearTimeout(timer);
      timer = setTimeout(() => setAnswer(null), LIKE_ANSWER_MS);
    });
    return () => {
      clearTimeout(timer);
      void unlisten.then((stop) => stop());
    };
  }, []);
  return answer;
}

interface TileProps {
  index: number;
  station: Station;
  selected: boolean;
}

function Tile({ index, station, selected }: TileProps) {
  const cover = usePlaylistCover(station.uri);
  const look = stationLooks[index % stationLooks.length];
  const classes = [
    "tile",
    selected && "selected",
    !station.available && "unavailable",
  ]
    .filter(Boolean)
    .join(" ");
  // Spotify does not allow anything on top of its pictures, so the name goes below the wheel.
  return (
    <SpotifyImage className={classes} src={cover} alt={station.name}>
      <div
        className={classes}
        style={{ background: look?.background, color: look?.ink }}
      >
        <StationIcon index={index} />
        <span>{station.name}</span>
      </div>
    </SpotifyImage>
  );
}

/** Shown once at the top when Spyral starts. Rust sends it again every moment it lasts. */
interface NoticeView {
  ready: boolean;
  failure: Failure | null;
  key: string;
}

function ReadyNotice({ notice }: { notice: NoticeView }) {
  return (
    <div className="notice-wrap">
      <div className="notice-pill" role="status">
        <img src={appLogo} alt="" />
        <strong>
          {notice.ready || !notice.failure
            ? "Spyral está lista"
            : failureMessages[notice.failure].title}
        </strong>
        <span className="notice-line" />
        {notice.ready ? (
          <span>
            Mantén <kbd>{notice.key}</kbd> para elegir estación
          </span>
        ) : (
          <span>Abre Spyral desde el ícono junto al reloj</span>
        )}
      </div>
    </div>
  );
}

/** Width of a tile plus the gap to the next one. */
const SLOT_PX = 120;
/** Width of the selected tile. */
const SELECTED_PX = 126;
/** Room on each side for a cover that slides in or out. */
const EDGE_PX = 48;
/** Extra room around the selected tile: it is bigger and has a red border. */
const SELECTED_GAP_PX = 16;

/** How many stations are shown on each side of the center: with four, both ends are the same. */
function maxOffset(count: number): number {
  if (count >= 7) return 3;
  if (count >= 4) return 2;
  return count === 3 ? 1 : 0;
}

/**
 * The shown stations plus an invisible one at each end, so a station slides in from the side
 * and the one that leaves slides out, instead of appearing or vanishing in place.
 */
function wheelOffsets(count: number): number[] {
  if (count === 2) return [0, 1];
  const side = maxOffset(count) + (count > 1 ? 1 : 0);
  return Array.from({ length: side * 2 + 1 }, (_, i) => i - side);
}

function reelWidth(count: number): number {
  if (count === 2) return SLOT_PX + SELECTED_PX + SELECTED_GAP_PX;
  const edges = count > 1 ? (EDGE_PX + SELECTED_GAP_PX) * 2 : 0;
  return maxOffset(count) * 2 * SLOT_PX + SELECTED_PX + edges;
}

/**
 * The wheel turns without end: each station on screen has a place that only grows or shrinks
 * by the steps taken, so React keeps the same tile and the CSS slides it to its new spot.
 * Right after the strip opens it jumps there without sliding.
 */
function useWheel(view: SelectorView | null): { position: number; still: boolean } {
  const turned = useRef<{
    view: SelectorView | null;
    center: number;
    position: number;
    seen: number;
    still: boolean;
  }>({ view: null, center: -1, position: 0, seen: 0, still: true });
  const state = turned.current;
  // Each update is counted once, even if React draws it twice.
  if (!view || view === state.view) return state;
  state.view = view;
  const now = Date.now();
  const count = view.stations.length;
  const reopened = now - state.seen > REOPENED_MS;
  if (view.center !== state.center) {
    if (state.center < 0 || reopened || count === 0) {
      state.position = view.center;
      state.still = true;
    } else {
      let step = (((view.center - state.center) % count) + count) % count;
      if (step > count / 2) step -= count;
      state.position += step;
      state.still = false;
    }
    state.center = view.center;
  } else if (!reopened) {
    state.still = false;
  }
  state.seen = now;
  return state;
}

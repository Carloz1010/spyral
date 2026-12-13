import { emit, listen } from "@tauri-apps/api/event";
import { useEffect, useRef, useState } from "react";
import { type LikeStatus, likeShortMessages } from "./likes";
import { failureMessages, refreshMessages } from "./messages";
import { preloadCovers, usePlaylistCover } from "./playlistCover";
import {
  radioState,
  type SelectorView,
  type Station,
  watchSelector,
} from "./radio";
import { SpotifyImage } from "./SpotifyImage";
import { SpotifyLogo } from "./SpotifyLogo";
import { StationIcon } from "./StationIcon";
import { stationLooks } from "./stationLooks";
import "./selector.css";

/** The strip at the top of the screen. Rust decides when it is visible and what is selected. */
export function Selector() {
  const [view, setView] = useState<SelectorView | null>(null);
  useEffect(() => watchSelector(setView), []);
  const liked = useLikeAnswer();
  const likedSongs = useLikedSongs(view?.track?.uri ?? null, view);
  useEffect(() => {
    void radioState().then((radio) =>
      preloadCovers(radio.stations.map((station) => station.uri)),
    );
  }, []);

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
        {visibleOffsets(count).map((offset) => {
          const index = (view.center + offset + count) % count;
          const station = view.stations[index];
          return (
            station && (
              <Tile
                key={offset}
                index={index}
                station={station}
                selected={offset === 0 && view.selected}
              />
            )
          );
        })}
        <span className="arrow">›</span>
        <div className="hints">
          <span>
            <kbd>↑</kbd>
            <kbd>↓</kbd> Volumen {view.volume}
          </span>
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
          {!isOff && (
            <span>
              <kbd>A</kbd> Apagar
            </span>
          )}
          <span>
            <kbd>R</kbd> {refreshMessages[view.refresh]}
          </span>
          <span className={liked === "saved" || liked === "already" ? "liked" : undefined}>
            <kbd>Q</kbd> {liked ? likeShortMessages[liked] : "♥ Me gusta"}
          </span>
        </div>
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
        <h1 className="playlist">{view.stations[view.center]?.name}</h1>
      ) : (
        <h1>Radio apagada</h1>
      )}
      <div className="now">
        {view.track && (
          <SpotifyImage className="cover-small" src={view.track.cover} alt="">
            <span className="cover-small" />
          </SpotifyImage>
        )}
        {view.track && (
          <div>
            <p className="song">{view.track.name}</p>
            <p>{view.track.artist}</p>
          </div>
        )}
        {view.track && likedSongs[view.track.uri] && (
          <svg
            className="now-heart"
            viewBox="0 0 24 24"
            role="img"
            aria-label="En tus Me gusta"
          >
            <path d="M12 20.5s-7.5-4.6-9.3-9.2C1.4 8 3.4 4.5 7 4.5c2 0 3.6 1.1 5 2.9 1.4-1.8 3-2.9 5-2.9 3.6 0 5.6 3.5 4.3 6.8-1.8 4.6-9.3 9.2-9.3 9.2z" />
          </svg>
        )}
        {!view.selected && <p>Usa ← → para elegir una estación</p>}
        <SpotifyLogo />
      </div>
    </div>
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

/** The stations form a wheel: with four, the one at both ends is the same. */
function visibleOffsets(count: number): number[] {
  if (count >= 7) return [-3, -2, -1, 0, 1, 2, 3];
  if (count >= 4) return [-2, -1, 0, 1, 2];
  if (count === 3) return [-1, 0, 1];
  return count === 2 ? [0, 1] : [0];
}

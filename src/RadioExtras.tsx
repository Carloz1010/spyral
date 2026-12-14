import { type CSSProperties, useEffect, useRef, useState } from "react";
import { onAir, position, setVolume, type Snapshot, type Track } from "./radio";
import { SpotifyImage } from "./SpotifyImage";
import { SpotifyLogo } from "./SpotifyLogo";

/** Sending every step of a drag would flood the radio; one every this many ms is enough. */
const VOLUME_EVERY_MS = 80;
/** The progress bar asks the radio again this often, in case its guess drifted. */
const PROGRESS_SYNC_MS = 15_000;
/** While a station is pointed at, what it plays is asked again this often. */
const PREVIEW_EVERY_MS = 3_000;

/** The volume of the radio, also from the main window. Same value as ↑ ↓ on the strip. */
export function VolumeControl({ volume }: { volume: number }) {
  const [draft, setDraft] = useState<number | null>(null);
  const lastSent = useRef(0);
  const shown = draft ?? volume;

  // The radio confirmed the volume being dragged: the slider follows the radio again.
  useEffect(() => {
    setDraft((now) => (now === volume ? null : now));
  }, [volume]);

  const send = (value: number, always: boolean) => {
    const now = Date.now();
    if (always || now - lastSent.current >= VOLUME_EVERY_MS) {
      lastSent.current = now;
      void setVolume(value);
    }
  };
  const finish = () => {
    if (draft !== null) send(draft, true);
  };

  return (
    <label className="volume" title="Volumen">
      <VolumeIcon level={shown} />
      <input
        type="range"
        min={0}
        max={100}
        step={1}
        value={shown}
        aria-label="Volumen"
        style={{ "--fill": `${shown}%` } as CSSProperties}
        onChange={(event) => {
          const value = Number(event.target.value);
          setDraft(value);
          send(value, false);
        }}
        onPointerUp={finish}
        onKeyUp={finish}
        onBlur={finish}
      />
      <span className="volume-number">{shown}</span>
    </label>
  );
}

function VolumeIcon({ level }: { level: number }) {
  return (
    <svg className="volume-icon" viewBox="0 0 24 24" aria-hidden="true">
      <path className="speaker" d="M4 9h4l5-4v14l-5-4H4z" />
      {level > 0 && <path d="M16 9.5a3.5 3.5 0 0 1 0 5" />}
      {level > 50 && <path d="M18.5 7a7 7 0 0 1 0 10" />}
      {level === 0 && <path d="M16 9.5l5 5m0-5l-5 5" />}
    </svg>
  );
}

/** A thin bar with how far the song has gone. Only to look at: a radio cannot skip. */
export function SongProgress({ radio }: { radio: Snapshot }) {
  const station = radio.current;
  const track = radio.track;
  const playing = radio.status === "on" && station !== null && track !== null;
  const [base, setBase] = useState<{ ms: number; at: number } | null>(null);
  const [now, setNow] = useState(() => performance.now());

  useEffect(() => {
    setBase(null);
    if (!playing || station === null) return;
    let gone = false;
    const sync = () =>
      void position(station).then((ms) => {
        if (!gone && ms !== null) setBase({ ms, at: performance.now() });
      });
    sync();
    const timer = setInterval(sync, PROGRESS_SYNC_MS);
    return () => {
      gone = true;
      clearInterval(timer);
    };
  }, [playing, station, track?.uri]);

  useEffect(() => {
    if (!base) return;
    const timer = setInterval(() => setNow(performance.now()), 500);
    return () => clearInterval(timer);
  }, [base]);

  if (!playing || !track || !base || track.duration_ms <= 0) return null;
  const elapsed = Math.min(track.duration_ms, base.ms + (now - base.at));
  const done = elapsed / track.duration_ms;
  return (
    <div className="progress">
      <span>{clock(elapsed)}</span>
      <span
        className="progress-bar"
        role="progressbar"
        aria-label="Avance de la canción"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={Math.round(done * 100)}
      >
        <span style={{ transform: `scaleX(${done})` }} />
      </span>
      <span>{clock(track.duration_ms)}</span>
    </div>
  );
}

function clock(ms: number): string {
  const seconds = Math.floor(ms / 1000);
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

/**
 * What the station under the mouse (or the keyboard) plays right now, without tuning it.
 * It sits beside the title of the stations, never on top of their pictures.
 */
export function StationPreview({
  radio,
  station,
}: {
  radio: Snapshot;
  station: number | null;
}) {
  const [track, setTrack] = useState<Track | null>(null);

  useEffect(() => {
    setTrack(null);
    if (station === null) return;
    let gone = false;
    const ask = () =>
      void onAir(station).then((found) => {
        if (!gone) setTrack(found);
      });
    ask();
    const timer = setInterval(ask, PREVIEW_EVERY_MS);
    return () => {
      gone = true;
      clearInterval(timer);
    };
  }, [station]);

  const name = station === null ? null : radio.stations[station]?.name;
  if (station === null || !name) {
    return (
      <p className="preview preview-hint">
        Pasa el mouse por una estación para ver qué suena ahora
      </p>
    );
  }
  if (!track) {
    return (
      <p className="preview preview-hint">
        {radio.stations[station]?.available ? "…" : `${name}: no disponible`}
      </p>
    );
  }
  const heard = radio.status === "on" && radio.current === station;
  return (
    <p className="preview" aria-live="polite">
      <span className="preview-where">{heard ? "Sonando aquí" : `Ahora en ${name}`}</span>
      <SpotifyImage className="preview-cover" src={track.cover} alt="">
        <span className="preview-cover" />
      </SpotifyImage>
      <span className="preview-song" title={`${track.name} · ${track.artist}`}>
        <b>{track.name}</b> · {track.artist}
      </span>
      <SpotifyLogo />
    </p>
  );
}

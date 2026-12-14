import { invoke } from "@tauri-apps/api/core";
import { type FormEvent, useEffect, useState } from "react";
import { playlistName, usePlaylistCover } from "./playlistCover";
import type { Snapshot } from "./radio";
import { SpotifyImage } from "./SpotifyImage";
import { StationIcon } from "./StationIcon";
import { stationLooks } from "./stationLooks";

/** Mirrors `StationConfig` in src-tauri/src/config.rs. */
interface StationEntry {
  name: string;
  uri: string;
}

const MAX_STATIONS = 40;
const FALLBACK_NAME = "Playlist nueva";

/**
 * The playlist in a link copied from Spotify ("Compartir → Copiar enlace"), like
 * https://open.spotify.com/playlist/37i9dQZF1DX10zKzsJ2jva?si=…, or `null` if it is not one.
 */
export function playlistUri(text: string): string | null {
  const id = /playlist[/:]([A-Za-z0-9]{22})(?![A-Za-z0-9])/.exec(text.trim())?.[1];
  return id ? `spotify:playlist:${id}` : null;
}

/** Add, change and remove stations. Nothing changes until "Guardar cambios". */
export function StationEditor({
  radio,
  onBack,
}: {
  radio: Snapshot;
  onBack: () => void;
}) {
  const [initial] = useState<StationEntry[]>(() =>
    radio.stations.map(({ name, uri }) => ({ name, uri })),
  );
  const [stations, setStations] = useState(initial);
  const [own, setOwn] = useState(false);
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [replacing, setReplacing] = useState<number | null>(null);

  useEffect(() => {
    void invoke<boolean>("stations_are_own").then(setOwn);
  }, []);
  useEffect(() => {
    const back = (event: KeyboardEvent) => {
      if (event.key === "Escape" && !event.defaultPrevented) onBack();
    };
    window.addEventListener("keydown", back);
    return () => window.removeEventListener("keydown", back);
  }, [onBack]);

  const changed =
    stations.length !== initial.length ||
    stations.some((station, index) => station.uri !== initial[index]?.uri);

  /** The station for a pasted link, or a message saying what is wrong with it. */
  const fromLink = async (
    link: string,
    except: number | null,
  ): Promise<StationEntry | string> => {
    const uri = playlistUri(link);
    if (!uri) {
      return "Eso no es un enlace de playlist. En Spotify usa Compartir → Copiar enlace.";
    }
    if (stations.some((station, index) => station.uri === uri && index !== except)) {
      return "Esa playlist ya es una de tus estaciones.";
    }
    return { uri, name: (await playlistName(uri)) ?? FALLBACK_NAME };
  };

  const add = async (link: string): Promise<string | null> => {
    const station = await fromLink(link, null);
    if (typeof station === "string") return station;
    setStations((now) => [...now, station]);
    return null;
  };

  const replace = async (index: number, link: string): Promise<string | null> => {
    const station = await fromLink(link, index);
    if (typeof station === "string") return station;
    setStations((now) => now.map((old, at) => (at === index ? station : old)));
    setReplacing(null);
    return null;
  };

  /** The order here is the order of the strip. */
  const move = (index: number, by: -1 | 1) =>
    setStations((now) => {
      const to = index + by;
      if (to < 0 || to >= now.length) return now;
      const next = [...now];
      const [moved] = next.splice(index, 1);
      if (moved) next.splice(to, 0, moved);
      return next;
    });

  const run = async (command: string, args?: Record<string, unknown>) => {
    setBusy(true);
    setProblem(null);
    try {
      await invoke<void>(command, args);
      onBack();
    } catch {
      setProblem("No se pudieron guardar las estaciones. Inténtalo otra vez.");
      setBusy(false);
    }
  };

  return (
    <main className="editor">
      <header>
        <button type="button" className="back" onClick={onBack}>
          ← Volver
        </button>
        <h1>Estaciones</h1>
      </header>

      <p className="editor-help">
        Cada estación es una playlist de Spotify. Para agregar una, en Spotify
        usa <b>Compartir → Copiar enlace</b> y pégalo abajo. Solo las playlists
        públicas muestran su portada. Con <b>↑ ↓</b> cambias el orden, que es el
        de la franja.
      </p>

      <ol className="editor-list">
        {stations.map((station, index) => (
          <li key={station.uri}>
            <Thumb uri={station.uri} index={index} />
            {replacing === index ? (
              <LinkForm
                label="Pega el enlace de la nueva playlist"
                action="Cambiar"
                onSubmit={(link) => replace(index, link)}
                onCancel={() => setReplacing(null)}
              />
            ) : (
              <>
                <span className="editor-name" title={station.name}>
                  {station.name}
                </span>
                <span className="editor-move">
                  <button
                    type="button"
                    aria-label={`Subir ${station.name}`}
                    title="Subir"
                    disabled={busy || index === 0}
                    onClick={() => move(index, -1)}
                  >
                    ↑
                  </button>
                  <button
                    type="button"
                    aria-label={`Bajar ${station.name}`}
                    title="Bajar"
                    disabled={busy || index === stations.length - 1}
                    onClick={() => move(index, 1)}
                  >
                    ↓
                  </button>
                </span>
                <button
                  type="button"
                  className="pill"
                  disabled={busy}
                  onClick={() => setReplacing(index)}
                >
                  Cambiar
                </button>
                <button
                  type="button"
                  className="pill"
                  disabled={busy || stations.length === 1}
                  title={
                    stations.length === 1
                      ? "Siempre debe quedar al menos una estación"
                      : undefined
                  }
                  onClick={() =>
                    setStations((now) => now.filter((_, at) => at !== index))
                  }
                >
                  Quitar
                </button>
              </>
            )}
          </li>
        ))}
      </ol>

      {stations.length < MAX_STATIONS && (
        <section className="editor-add">
          <h2>Agregar estación</h2>
          <LinkForm
            label="Pega aquí el enlace de una playlist"
            action="Agregar"
            onSubmit={add}
          />
        </section>
      )}

      {problem && (
        <p className="editor-problem" role="alert">
          {problem}
        </p>
      )}

      <footer>
        <button
          type="button"
          className="editor-save"
          disabled={busy || !changed}
          onClick={() => void run("save_stations", { stations })}
        >
          {busy ? "Guardando…" : "Guardar cambios"}
        </button>
        {own && (
          <button
            type="button"
            className="pill"
            disabled={busy}
            onClick={() => void run("reset_stations")}
          >
            Volver a las originales
          </button>
        )}
      </footer>
      <p className="editor-help">
        Al guardar, la radio se reinicia unos segundos y lee las playlists
        nuevas.
      </p>
    </main>
  );
}

/** A field for a link, which says right there what is wrong with it. */
function LinkForm({
  label,
  action,
  onSubmit,
  onCancel,
}: {
  label: string;
  action: string;
  /** Answers with a problem to show, or `null` if the link was taken. */
  onSubmit: (link: string) => Promise<string | null>;
  onCancel?: () => void;
}) {
  const [link, setLink] = useState("");
  const [problem, setProblem] = useState<string | null>(null);
  const [checking, setChecking] = useState(false);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setChecking(true);
    const answer = await onSubmit(link);
    setChecking(false);
    setProblem(answer);
    if (!answer) setLink("");
  };

  return (
    <form className="link-form" onSubmit={(event) => void submit(event)}>
      <div className="link-row">
        <input
          value={link}
          onChange={(event) => {
            setLink(event.target.value);
            setProblem(null);
          }}
          onKeyDown={(event) => {
            // Esc closes this field, not the whole screen.
            if (event.key === "Escape" && onCancel) {
              event.preventDefault();
              onCancel();
            }
          }}
          placeholder="https://open.spotify.com/playlist/…"
          aria-label={label}
          autoFocus={Boolean(onCancel)}
          spellCheck={false}
        />
        <button type="submit" className="pill" disabled={checking || !link.trim()}>
          {checking ? "Buscando…" : action}
        </button>
        {onCancel && (
          <button type="button" className="pill" onClick={onCancel}>
            Cancelar
          </button>
        )}
      </div>
      {problem && <p className="editor-problem">{problem}</p>}
    </form>
  );
}

function Thumb({ uri, index }: { uri: string; index: number }) {
  const cover = usePlaylistCover(uri);
  const look = stationLooks[index % stationLooks.length];
  return (
    <span className="editor-thumb">
      <SpotifyImage src={cover} alt="">
        <span
          className="own-picture"
          style={{ background: look?.background, color: look?.ink }}
        >
          <StationIcon index={index} />
        </span>
      </SpotifyImage>
    </span>
  );
}

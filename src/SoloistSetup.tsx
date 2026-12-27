import { invoke } from "@tauri-apps/api/core";
import {
  type ClipboardEvent,
  type FormEvent,
  type ReactNode,
  useCallback,
  useEffect,
  useRef,
  useState,
} from "react";
import { retry, type Snapshot } from "./radio";
import { getSettings } from "./settingsApi";
import type { Flow, Screen } from "./setupFlow";
import { SpotifyImage } from "./SpotifyImage";
import { SpotifyLogo } from "./SpotifyLogo";
import { OnAir } from "./Swirl";

const DOWNLOAD_PAGE =
  "https://developer.spotify.com/documentation/soloist/reference/downloads-and-updates";
const KEY_PAGE = "https://developer.spotify.com/dashboard/soloist";
/** How often Downloads is checked while that screen is open. */
const LOOK_MS = 1_000;

const openPage = (url: string) => void invoke<void>("open_spotify_page", { url });

interface Props {
  flow: Flow;
  radio: Snapshot;
  onBegin: () => void;
  onFinish: () => void;
  onSettings: () => void;
}

/** Guides the person from nothing to music, one thing per screen. */
export function SoloistSetup({ flow, radio, onBegin, onFinish, onSettings }: Props) {
  const { screen, firstTime } = flow;
  return (
    <main className="setup">
      {firstTime && screen && <Progress screen={screen} />}
      <section className="setup-screen" aria-live="polite" key={screen}>
        {screen === "welcome" && <Welcome onBegin={onBegin} />}
        {screen === "download" && <DownloadSoloist radio={radio} />}
        {screen === "key" && <Key radio={radio} />}
        {screen === "connect" && <Connect />}
        {screen === "done" && <Done radio={radio} onFinish={onFinish} />}
      </section>
      {screen !== "done" && (
        <footer>
          <button type="button" className="setup-link" onClick={onSettings}>
            Configuración
          </button>
        </footer>
      )}
    </main>
  );
}

const STEPS: readonly Screen[] = ["download", "key", "connect"];

function Progress({ screen }: { screen: Screen }) {
  const at = screen === "done" ? STEPS.length : STEPS.indexOf(screen);
  return (
    <div
      className="setup-progress"
      role="img"
      aria-label={
        at < 0 || at >= STEPS.length
          ? `${STEPS.length} pasos`
          : `Paso ${at + 1} de ${STEPS.length}`
      }
    >
      {STEPS.map((step, index) => (
        <span key={step} className={index <= at ? "reached" : undefined} />
      ))}
    </div>
  );
}

function Welcome({ onBegin }: { onBegin: () => void }) {
  return (
    <>
      <h1>Tu radio, en unos minutos</h1>
      <p>
        Necesitas <strong>Spotify Premium</strong>. Son tres pasos y solo se
        hacen una vez.
      </p>
      <button type="button" className="pill primary" onClick={onBegin}>
        Empezar
      </button>
    </>
  );
}

/** Mirrors `Outcome` in src-tauri/src/installer.rs. */
type Outcome = "installed" | "sameVersion" | "notSpotify" | "broken" | "cannotCopy";

const outcomeTexts: Record<Exclude<Outcome, "installed">, string> = {
  sameVersion:
    "El ZIP que hay en Descargas es la versión que ya tenías. Descarga la nueva desde el botón.",
  notSpotify:
    "Ese archivo no es el oficial de Spotify, así que no lo instalé. Descárgalo desde el botón.",
  broken: "Ese archivo no abre: quizá la descarga quedó a medias. Descárgalo de nuevo.",
  cannotCopy: "No se pudo instalar en la carpeta Soloist.",
};

/**
 * Looks for the ZIP in Downloads while this screen is open, and installs it once it stops growing.
 * Each download is tried once. Rust does not look while the window is closed.
 */
function useDownload(radio: Snapshot) {
  const [state, setState] = useState<"waiting" | "installing" | Outcome>("waiting");
  const tried = useRef<string | null>(null);
  const failure = useRef(radio.failure);
  failure.current = radio.failure;

  useEffect(() => {
    let stopped = false;
    let timer = 0;
    let last: string | null = null;
    const look = async () => {
      // Its name and size: twice the same means that it stopped growing.
      const found = await invoke<string | null>("soloist_download");
      if (!stopped && found && found === last && found !== tried.current) {
        tried.current = found;
        setState("installing");
        const outcome = await invoke<Outcome>("install_soloist");
        // It may have been installed just before, while this screen was closed.
        const isThere = outcome === "sameVersion" && failure.current === "notInstalled";
        const ready = outcome === "installed" || isThere;
        if (ready) await retry();
        if (!stopped) setState(ready ? "installed" : outcome);
      }
      last = found;
      if (!stopped) timer = window.setTimeout(() => void look(), LOOK_MS);
    };
    void look();
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, []);

  // Installed, but the radio complains again: that version had already expired.
  useEffect(() => {
    if (radio.failure === "expired") {
      setState((now) => (now === "installed" ? "sameVersion" : now));
    }
  }, [radio.failure]);

  return {
    state,
    tryAgain: () => {
      tried.current = null;
      setState("waiting");
    },
  };
}

function DownloadSoloist({ radio }: { radio: Snapshot }) {
  const { state, tryAgain } = useDownload(radio);
  const [byHand, setByHand] = useState(false);
  // While the radio starts again the reason is not known, and the title must not change.
  const [expired, setExpired] = useState(radio.failure === "expired");
  useEffect(() => {
    if (radio.failure) setExpired(radio.failure === "expired");
  }, [radio.failure]);

  const problem =
    state === "waiting" || state === "installing" || state === "installed"
      ? null
      : outcomeTexts[state];
  return (
    <>
      <h1>{expired ? "Esta versión de Soloist caducó" : "Descarga Soloist"}</h1>
      <p>
        {expired
          ? "Pasa cada cierto tiempo. Descarga la nueva y Spyral la cambia; tu clave y tu cuenta se conservan."
          : "Es el reproductor oficial de Spotify que usa Spyral para sonar."}{" "}
        En la página, elige el archivo de <strong>Windows x86_64</strong>.
      </p>
      <button
        type="button"
        className="pill primary"
        onClick={() => openPage(DOWNLOAD_PAGE)}
      >
        Abrir la página de Spotify
      </button>
      {problem ? (
        <p className="setup-problem" role="alert">
          {problem}
          {state === "cannotCopy" && (
            <button type="button" className="setup-link" onClick={tryAgain}>
              Reintentar
            </button>
          )}
        </p>
      ) : (
        <Waiting>
          {state === "waiting"
            ? "Esperando la descarga…"
            : state === "installing"
              ? "Instalando…"
              : "Instalado. Comprobando…"}
        </Waiting>
      )}
      <p className="setup-small">
        Déjalo en Descargas: Spyral lo encuentra y lo instala solo.
      </p>
      <button
        type="button"
        className="setup-link"
        aria-expanded={byHand}
        onClick={() => setByHand((now) => !now)}
      >
        ¿No avanza? Hazlo a mano
      </button>
      {byHand && (
        <div className="setup-by-hand">
          <p>
            Descomprime el ZIP y copia todo lo que trae, con soloist.exe, en la
            carpeta Soloist.
          </p>
          <button
            type="button"
            className="pill"
            onClick={() => void invoke<void>("open_soloist_folder")}
          >
            Abrir la carpeta
          </button>
          <button type="button" className="pill" onClick={() => void retry()}>
            Comprobar
          </button>
        </div>
      )}
    </>
  );
}

function Key({ radio }: { radio: Snapshot }) {
  const [key, setKey] = useState("");
  const [note, setNote] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [rejected, setRejected] = useState(radio.failure === "keyRejected");
  useEffect(() => {
    if (radio.failure) setRejected(radio.failure === "keyRejected");
  }, [radio.failure]);
  const checking = saving || radio.failure === null;

  /** `save` keeps the key in Windows; its errors never contain it. */
  const keep = useCallback(async (save: () => Promise<void>, invalid: string) => {
    setSaving(true);
    setNote(null);
    try {
      await save();
      await retry();
    } catch (error) {
      setNote(
        error === "invalid"
          ? invalid
          : "No se pudo guardar la clave en Windows. Inténtalo otra vez.",
      );
    } finally {
      // The key never stays on screen or in memory longer than needed.
      setKey("");
      setSaving(false);
    }
  }, []);
  const saveText = (text: string) =>
    void keep(
      () => invoke<void>("save_soloist_key", { key: text }),
      "Eso no parece una clave: cópiala de nuevo, sin espacios.",
    );
  const paste = () =>
    void keep(
      () => invoke<void>("paste_soloist_key"),
      "Lo último que copiaste no parece una clave. Cópiala en tu panel y vuelve a pulsar Pegar.",
    );

  return (
    <>
      <h1>{rejected ? "Spotify rechazó la clave" : "Crea tu clave"}</h1>
      <p>
        {rejected
          ? "Genera una clave nueva en tu panel de Spotify, cópiala y vuelve aquí."
          : "Genérala en tu panel de Spotify (acepta los términos si los pide), cópiala y vuelve aquí. Es personal: no la compartas."}
      </p>
      <button
        type="button"
        className="pill primary"
        onClick={() => openPage(KEY_PAGE)}
      >
        Crear mi clave
      </button>
      <form
        className="setup-key"
        onSubmit={(event: FormEvent) => {
          event.preventDefault();
          if (key.trim() !== "") saveText(key);
        }}
      >
        <input
          type="password"
          value={key}
          disabled={checking}
          onChange={(event) => setKey(event.target.value)}
          onPaste={(event: ClipboardEvent) => {
            event.preventDefault();
            saveText(event.clipboardData.getData("text"));
          }}
          placeholder="Pega aquí tu clave"
          aria-label="Clave de Soloist"
          autoComplete="off"
          spellCheck={false}
        />
        <button type="button" className="pill" disabled={checking} onClick={paste}>
          Pegar
        </button>
      </form>
      {note ? (
        <p className="setup-problem" role="alert">
          {note}
        </p>
      ) : checking ? (
        <Waiting>Guardada. Abriendo Soloist…</Waiting>
      ) : (
        <p className="setup-small">
          Se guarda en Windows, solo en esta PC, y no se muestra.
        </p>
      )}
    </>
  );
}

function Connect() {
  return (
    <>
      <h1>Conecta tu Spotify</h1>
      <p>
        Abre Spotify, toca el ícono de dispositivos y elige{" "}
        <strong>Spyral</strong>. Sirve en esta PC o en tu teléfono con el mismo
        wifi.
      </p>
      <div className="setup-devices" aria-hidden="true">
        <svg viewBox="0 0 24 24">
          <path d="M9 18H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1h13M6 21h3" />
          <rect x="12" y="8" width="9" height="13" rx="1.5" />
          <circle cx="16.5" cy="16" r="2.2" />
          <path d="M16.5 11h.01" />
        </svg>
        <span>→</span>
        <ul>
          <li>Esta computadora</li>
          <li className="chosen">Spyral</li>
        </ul>
      </div>
      <button
        type="button"
        className="pill primary"
        onClick={() => void invoke<void>("open_spotify")}
      >
        Abrir Spotify
      </button>
      <Waiting>Esperando la conexión…</Waiting>
    </>
  );
}

/** Only the first time: it waits for the playlists, plays the first station and teaches the key. */
function Done({ radio, onFinish }: { radio: Snapshot; onFinish: () => void }) {
  const [selectorKey, setSelectorKey] = useState("Tab");
  useEffect(() => {
    void getSettings().then((settings) => setSelectorKey(settings.key));
  }, []);

  const track = radio.status === "on" ? radio.track : null;
  const ready = radio.stations.filter((station) => station.available).length;
  return (
    <>
      <h1>{track ? "Ya está sonando" : "Ya casi"}</h1>
      {track ? (
        <div className="setup-song">
          <SpotifyImage src={track.cover} alt={`Portada de ${track.name}`}>
            <div className="no-picture" />
          </SpotifyImage>
          <div>
            <p className="song-title" title={track.name}>
              {track.name}
            </p>
            <p title={track.artist}>{track.artist}</p>
            <SpotifyLogo />
          </div>
        </div>
      ) : (
        <Waiting>
          {radio.status === "preparing"
            ? `Leyendo tus playlists: ${ready} de ${radio.stations.length}. Solo tarda la primera vez.`
            : radio.status === "off" && radio.last !== null
              ? "La radio está apagada."
              : "Sintonizando la primera estación…"}
        </Waiting>
      )}
      <p>
        Mantén <kbd>{selectorKey}</kbd> en cualquier momento para elegir
        estación. Spyral vive junto al reloj: puedes cerrar esta ventana.
      </p>
      <button type="button" className="pill primary" onClick={onFinish}>
        Ir a la radio
      </button>
    </>
  );
}

function Waiting({ children }: { children: ReactNode }) {
  return (
    <p className="setup-waiting" role="status">
      <OnAir playing />
      <span>{children}</span>
    </p>
  );
}

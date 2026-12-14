import { invoke } from "@tauri-apps/api/core";
import {
  type FormEvent,
  type ReactNode,
  useCallback,
  useEffect,
  useState,
} from "react";
import appLogo from "./assets/spyral-logo.svg";
import { type Failure, openSettings, retry } from "./radio";

/** Mirrors `Setup` in src-tauri/src/soloist.rs. */
interface Setup {
  installed: boolean;
  hasKey: boolean;
}

const DOWNLOAD_PAGE =
  "https://developer.spotify.com/documentation/soloist/reference/downloads-and-updates";
const KEY_PAGE = "https://developer.spotify.com/dashboard/soloist";

/** The problems this assistant can solve with the person. */
const SETUP_FAILURES: readonly Failure[] = [
  "notInstalled",
  "noKey",
  "keyRejected",
  "expired",
];

export function needsSetup(failure: Failure | null): failure is Failure {
  return failure !== null && SETUP_FAILURES.includes(failure);
}

const intros: Partial<Record<Failure, { title: string; help: string }>> = {
  expired: {
    title: "Esta versión de Soloist caducó",
    help: "Spotify renueva Soloist cada pocos meses. Descarga la versión nueva y reemplaza los archivos de la carpeta Soloist.",
  },
  keyRejected: {
    title: "Spotify rechazó la clave",
    help: "Genera una clave nueva en tu panel de Spotify y guárdala aquí.",
  },
};

const openPage = (url: string) => invoke<void>("open_spotify_page", { url });

/** Guides the person through getting Soloist and its key, without a terminal. */
export function SoloistSetup({ failure }: { failure: Failure }) {
  const [setup, setSetup] = useState<Setup | null>(null);
  const [key, setKey] = useState("");
  const [note, setNote] = useState<string | null>(null);
  const [checking, setChecking] = useState(false);

  const load = useCallback(async () => {
    setSetup(await invoke<Setup>("soloist_setup"));
  }, []);

  // The person comes back from the browser or File Explorer: look again.
  useEffect(() => {
    void load();
    const again = () => void load();
    window.addEventListener("focus", again);
    return () => window.removeEventListener("focus", again);
  }, [load]);

  // A new problem (or the same one after a try) means the check ended.
  useEffect(() => {
    setChecking(false);
    void load();
  }, [failure, load]);

  const check = async () => {
    setChecking(true);
    await retry();
    // If it works this screen goes away; if not, the radio reports the problem again.
    setTimeout(() => {
      setChecking(false);
      void load();
    }, 8_000);
  };

  const saveKey = async (event: FormEvent) => {
    event.preventDefault();
    try {
      await invoke<void>("save_soloist_key", { key });
      setNote("Clave guardada en el Administrador de credenciales de Windows.");
      await load();
      await check();
    } catch (error) {
      setNote(
        error === "invalid"
          ? "Eso no parece una clave: cópiala de nuevo, sin espacios."
          : "No se pudo guardar la clave en Windows. Inténtalo otra vez.",
      );
    } finally {
      // The key never stays on screen or in memory longer than needed.
      setKey("");
    }
  };

  const expired = failure === "expired";
  const programReady = Boolean(setup?.installed) && !expired;
  const keyReady = Boolean(setup?.hasKey) && failure !== "keyRejected";
  const intro = intros[failure] ?? {
    title: "Configura Soloist",
    help: "Spyral suena con Soloist, el reproductor oficial de Spotify para desarrolladores (necesitas Premium). Son tres pasos y solo se hacen una vez.",
  };

  return (
    <main className="setup">
      <header>
        <img src={appLogo} alt="" />
        <div>
          <h1>{intro.title}</h1>
          <p>{intro.help}</p>
        </div>
      </header>

      <ol>
        <Step
          number={1}
          done={programReady}
          title="Descarga Soloist para Windows"
          action={
            <button type="button" onClick={() => void openPage(DOWNLOAD_PAGE)}>
              Abrir la descarga
            </button>
          }
        >
          <p>En «Download archives», el archivo de Windows (x86_64).</p>
        </Step>

        <Step
          number={2}
          done={programReady}
          title="Descomprime el ZIP en la carpeta Soloist"
          action={
            <button
              type="button"
              onClick={() => void invoke<void>("open_soloist_folder")}
            >
              Abrir la carpeta
            </button>
          }
        >
          <p>
            Copia ahí todo lo que trae el ZIP, con soloist.exe.
            {expired && " Reemplaza los archivos viejos."}
          </p>
        </Step>

        <Step
          number={3}
          done={keyReady}
          title="Guarda tu clave de Soloist"
          action={
            <button type="button" onClick={() => void openPage(KEY_PAGE)}>
              Abrir mi panel
            </button>
          }
        >
          <p>
            Genera la clave en tu panel de Spotify (acepta los términos si los
            pide) y pégala aquí. Se guarda en Windows y no se muestra.
          </p>
          <form className="key" onSubmit={(event) => void saveKey(event)}>
            <input
              type="password"
              value={key}
              onChange={(event) => setKey(event.target.value)}
              placeholder="Pega aquí tu clave"
              aria-label="Clave de Soloist"
              autoComplete="off"
              spellCheck={false}
            />
            <button type="submit" disabled={key.trim() === ""}>
              Guardar
            </button>
          </form>
        </Step>
      </ol>

      {note && (
        <p className="setup-note" role="status">
          {note}
        </p>
      )}

      <footer>
        <button
          type="button"
          className="setup-check"
          disabled={checking}
          onClick={() => {
            setNote(null);
            void check();
          }}
        >
          {checking ? "Comprobando…" : "Comprobar"}
        </button>
        <button
          type="button"
          className="setup-link"
          onClick={() => void openSettings()}
        >
          Configuración
        </button>
      </footer>
    </main>
  );
}

function Step({
  number,
  done,
  title,
  action,
  children,
}: {
  number: number;
  done: boolean;
  title: string;
  /** The button that opens the page or folder of this step, on the right. */
  action: ReactNode;
  children: ReactNode;
}) {
  return (
    <li className={done ? "done" : undefined}>
      <span className="setup-mark" aria-hidden="true">
        {done ? "✓" : number}
      </span>
      <div>
        <h2>
          {title}
          {done && <span className="setup-ready">Listo</span>}
        </h2>
        {!done && children}
      </div>
      {!done && <div className="setup-action">{action}</div>}
    </li>
  );
}

import { useEffect, useState } from "react";
import {
  account,
  connect,
  disconnect,
  type LikeStatus,
  likeMessages,
} from "./likes";
import { failureMessages } from "./messages";
import { type Snapshot, watchRadio } from "./radio";
import { NEVER, USES } from "./privacy";
import {
  getSettings,
  openDashboard,
  openTerms,
  pairAccount,
  type Settings as SettingsData,
  selectorKeyName,
  setAutostart,
  setLiveTuning,
  setClientId,
  setSelectorKey,
  setVolumeStep,
  watchSettings,
} from "./settingsApi";

/** The settings, shown inside the main window. "Volver" (or Esc) goes back to the radio. */
export function Settings({ onBack }: { onBack: () => void }) {
  const [settings, setSettings] = useState<SettingsData | null>(null);
  const [radio, setRadio] = useState<Snapshot | null>(null);
  const [problem, setProblem] = useState<string | null>(null);
  useEffect(() => watchSettings(setSettings), []);
  useEffect(() => watchRadio(setRadio), []);
  useEffect(() => {
    const back = (event: KeyboardEvent) => {
      // While a new key is being picked, Esc only cancels that.
      if (event.key === "Escape" && !event.defaultPrevented) onBack();
    };
    window.addEventListener("keydown", back);
    return () => window.removeEventListener("keydown", back);
  }, [onBack]);

  if (!settings || !radio) return null;

  // Every change is saved at once; if it fails, the window shows what is really saved.
  const save = (change: Promise<void>, failure: string) => {
    setProblem(null);
    void change
      .catch(() => setProblem(failure))
      .finally(() => void getSettings().then(setSettings));
  };

  return (
    <main className="settings">
      <header>
        <button type="button" className="back" onClick={onBack}>
          ← Volver
        </button>
        <h1>Configuración</h1>
      </header>

      <section>
        <h2>Tecla del selector</h2>
        <p>Mantenla pulsada más de un segundo para elegir estación.</p>
        <KeyPicker
          current={settings.key}
          onPick={(key) =>
            save(setSelectorKey(key), "No se pudo guardar la tecla.")
          }
        />
        <label className="check">
          <input
            type="checkbox"
            checked={settings.liveTuning}
            onChange={(event) =>
              save(
                setLiveTuning(event.target.checked),
                "No se pudo guardar el cambio.",
              )
            }
          />
          Sonar mientras recorres las estaciones
        </label>
        <p>
          Al detenerte en una estación empieza a sonar, sin soltar la tecla.
          Apagado, cambia solo al soltarla.
        </p>
      </section>

      <section>
        <h2>Volumen</h2>
        <p>Cuánto sube o baja cada toque de ↑ ↓ con el selector abierto.</p>
        <div className="choices" role="radiogroup" aria-label="Paso del volumen">
          {settings.volumeSteps.map((step) => (
            <button
              key={step}
              type="button"
              role="radio"
              aria-checked={settings.volumeStep === step}
              onClick={() =>
                save(setVolumeStep(step), "No se pudo guardar el volumen.")
              }
            >
              {step} puntos
            </button>
          ))}
        </div>
      </section>

      <section>
        <h2>Inicio</h2>
        <label className="check">
          <input
            type="checkbox"
            checked={settings.autostart}
            onChange={(event) =>
              save(
                setAutostart(event.target.checked),
                "Windows no permitió cambiar el inicio.",
              )
            }
          />
          Abrir Spyral al iniciar Windows
        </label>
      </section>

      <section>
        <h2>Cuenta de Spotify</h2>
        <Account radio={radio} deviceName={settings.deviceName} />
      </section>

      <section>
        <h2>Me gusta</h2>
        <Likes
          clientId={settings.clientId}
          onClientId={(id) =>
            save(setClientId(id), "Ese Client ID no es válido.")
          }
        />
      </section>

      <section>
        <h2>Tus datos</h2>
        <h3>Lo que Spyral usa</h3>
        <ul className="data-list">
          {USES.map((line) => (
            <li key={line}>{line}</li>
          ))}
        </ul>
        <h3>Lo que nunca toma</h3>
        <ul className="data-list never">
          {NEVER.map((line) => (
            <li key={line}>{line}</li>
          ))}
        </ul>
        <button type="button" className="link" onClick={() => void openTerms()}>
          Leer el acuerdo de uso y privacidad completo
        </button>
      </section>

      {problem && (
        <p className="problem" role="alert">
          {problem}
        </p>
      )}
      <p className="version">Spyral {settings.version}</p>
    </main>
  );
}

/** Where the connection with the Spotify Web API stands. */
type Link =
  | { kind: "checking" }
  | { kind: "connected"; name: string }
  | { kind: "waiting" }
  /** There is a permission, but Spotify cannot be asked right now. */
  | { kind: "unreachable"; problem: LikeStatus }
  | { kind: "disconnected"; problem: LikeStatus | null };

function Likes({
  clientId,
  onClientId,
}: {
  clientId: string;
  onClientId: (id: string) => void;
}) {
  const [link, setLink] = useState<Link>({ kind: "checking" });
  const [draft, setDraft] = useState("");

  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    if (!clientId) return;
    let gone = false;
    setLink({ kind: "checking" });
    void account().then(({ name, problem }) => {
      if (gone) return;
      if (name) {
        setLink({ kind: "connected", name });
      } else if (problem === "busy" || problem === "offline" || problem === "failed") {
        // Only Spotify's answer is missing: the permission is still there.
        setLink({ kind: "unreachable", problem });
      } else {
        const shown = problem === "notConnected" ? null : (problem ?? null);
        setLink({ kind: "disconnected", problem: shown });
      }
    });
    return () => {
      gone = true;
    };
  }, [clientId, attempt]);

  if (!clientId) {
    return (
      <div className="likes">
        <p>
          Para guardar canciones con Q, Spyral necesita una app tuya en Spotify.
          Es gratis y se hace una sola vez:
        </p>
        <ol>
          <li>
            Abre el{" "}
            <button type="button" className="link" onClick={() => void openDashboard()}>
              panel de desarrolladores de Spotify
            </button>{" "}
            e inicia sesión.
          </li>
          <li>Pulsa «Create app». Nombre: Spyral. Descripción: la que quieras.</li>
          <li>
            En «Redirect URIs» escribe <code>http://127.0.0.1:8000/callback</code>{" "}
            y pulsa «Add».
          </li>
          <li>
            Marca «I understand and agree…» y pulsa «Save». Se abre la página de tu app.
          </li>
          <li>
            Arriba, en «Client ID», copia el código de 32 letras y números y pégalo aquí. El «Client
            secret» no hace falta.
          </li>
        </ol>
        <p className="hint">
          ¿Ya creaste la app en el teléfono? Usa la misma: en su página pulsa «Edit», agrega la
          dirección del paso 3 en «Redirect URIs» con «Add» y pulsa «Save».
        </p>
        <div className="key-picker">
          <input
            type="text"
            aria-label="Client ID"
            placeholder="Client ID"
            spellCheck={false}
            value={draft}
            onChange={(event) => setDraft(event.target.value.trim())}
          />
          <button
            type="button"
            className="secondary"
            disabled={draft.length === 0}
            onClick={() => onClientId(draft)}
          >
            Guardar
          </button>
        </div>
      </div>
    );
  }

  const start = () => {
    setLink({ kind: "waiting" });
    void connect().then((result) => {
      const failed = result in likeMessages;
      setLink(
        failed
          ? { kind: "disconnected", problem: result as LikeStatus }
          : { kind: "connected", name: result },
      );
    });
  };

  return (
    <div className="likes">
      {link.kind === "checking" && <p className="state">Comprobando…</p>}
      {link.kind === "waiting" && (
        <>
          <p className="state">Acepta en tu navegador…</p>
          <p>Se abrió la página oficial de Spotify. Cuando aceptes, vuelve aquí.</p>
        </>
      )}
      {link.kind === "connected" && (
        <>
          <p className="state">Conectada como {link.name}</p>
          <p>
            Con el selector abierto, Q guarda la canción que suena. Usa la misma cuenta
            que escucha en Spyral.
          </p>
          <button
            type="button"
            className="secondary"
            onClick={() =>
              void disconnect().then(() =>
                setLink({ kind: "disconnected", problem: null }),
              )
            }
          >
            Desconectar
          </button>
        </>
      )}
      {link.kind === "unreachable" && (
        <>
          <p className="state">Conectada</p>
          <p className="problem">
            {link.problem === "offline"
              ? "Sin internet: no se pudo comprobar con Spotify."
              : likeMessages[link.problem]}
          </p>
          <button
            type="button"
            className="secondary"
            onClick={() => setAttempt((n) => n + 1)}
          >
            Comprobar de nuevo
          </button>
        </>
      )}
      {link.kind === "disconnected" && (
        <>
          <p className="state">Sin conectar</p>
          {link.problem && <p className="problem">{connectProblem(link.problem)}</p>}
          <p>Se abrirá la página oficial de Spotify para que des permiso.</p>
          <div className="choices">
            <button type="button" className="secondary" onClick={start}>
              Conectar
            </button>
            <button type="button" className="secondary" onClick={() => onClientId("")}>
              Cambiar Client ID
            </button>
          </div>
        </>
      )}
      <p className="hint">
        El permiso dura 180 días y se guarda en el Administrador de credenciales de
        Windows.
      </p>
    </div>
  );
}

function connectProblem(problem: LikeStatus): string {
  if (problem === "notAllowed") {
    return "Tu cuenta no está agregada a la app. Agrégala en «User Management» del panel de Spotify.";
  }
  if (problem === "offline") return "Sin internet. Inténtalo de nuevo.";
  if (problem === "busy") return likeMessages.busy;
  if (problem === "expired") return "El permiso venció o se quitó en Spotify. Vuelve a conectar.";
  return "No se pudo conectar. Revisa el Client ID y la Redirect URI, y vuelve a intentarlo.";
}

function KeyPicker({
  current,
  onPick,
}: {
  current: string;
  onPick: (key: string) => void;
}) {
  const [listening, setListening] = useState(false);
  const [wrong, setWrong] = useState(false);

  // Only while waiting, and only inside this window: nothing is kept but the chosen key.
  useEffect(() => {
    if (!listening) return;
    const onKey = (event: KeyboardEvent) => {
      event.preventDefault();
      if (event.key === "Escape") {
        setListening(false);
        return;
      }
      const name = selectorKeyName(event);
      if (!name) {
        setWrong(true);
        return;
      }
      setListening(false);
      setWrong(false);
      if (name !== current) onPick(name);
    };
    window.addEventListener("keydown", onKey, true);
    return () => window.removeEventListener("keydown", onKey, true);
  }, [listening, current, onPick]);

  return (
    <div className="key-picker">
      <kbd>{current}</kbd>
      <button
        type="button"
        className="secondary"
        onClick={() => {
          setWrong(false);
          setListening(!listening);
        }}
      >
        {listening ? "Cancelar" : "Cambiar"}
      </button>
      {listening && (
        <p className={wrong ? "problem" : undefined} aria-live="polite">
          {wrong
            ? "Esa no se puede usar. Pulsa Tab o una tecla de F1 a F12."
            : "Pulsa Tab o una tecla de F1 a F12."}
        </p>
      )}
    </div>
  );
}

function Account({ radio, deviceName }: { radio: Snapshot; deviceName: string }) {
  if (radio.status === "pairing") {
    return (
      <div className="account">
        <p className="state">Esperando la otra cuenta…</p>
        <ol>
          <li>Abre Spotify en esta PC o en tu celular con la cuenta que quieres usar.</li>
          <li>
            Toca el ícono de dispositivos y elige «{deviceName}». La radio volverá
            sola.
          </li>
        </ol>
        <button
          type="button"
          className="secondary"
          onClick={() => void pairAccount(false)}
        >
          Dejar de esperar
        </button>
        <p className="hint">
          La cuenta anterior ya se desconectó. Para volver a ella, elige «
          {deviceName}» desde su app de Spotify.
        </p>
      </div>
    );
  }

  return <Connection radio={radio} deviceName={deviceName} />;
}

function Connection({ radio, deviceName }: { radio: Snapshot; deviceName: string }) {
  const [confirming, setConfirming] = useState(false);

  const connected = ["off", "tuning", "on"].includes(radio.status);
  const noSession = radio.failure === "noSession";
  const state = connected
    ? "Conectada"
    : noSession
      ? "Sin conectar"
      : radio.failure
        ? failureMessages[radio.failure].title
        : "Comprobando…";
  return (
    <div className="account">
      <p className="state">{state}</p>
      <p>
        Spyral aparece en Spotify como el dispositivo «{deviceName}».
        {noSession && ` Elígelo en la app de Spotify para conectar tu cuenta.`}
      </p>
      {confirming ? (
        <div className="confirm">
          <p>
            Spyral desconectará la cuenta actual y esperará a que elijas «
            {deviceName}» desde la app de Spotify de la otra cuenta. La música se
            detiene mientras tanto.
          </p>
          <div className="choices">
            <button
              type="button"
              className="secondary"
              onClick={() => {
                setConfirming(false);
                void pairAccount(true);
              }}
            >
              Desconectar y cambiar
            </button>
            <button
              type="button"
              className="secondary"
              onClick={() => setConfirming(false)}
            >
              No, dejarla así
            </button>
          </div>
        </div>
      ) : (
        <button
          type="button"
          className="secondary"
          disabled={!connected && !noSession}
          onClick={() => setConfirming(true)}
        >
          Cambiar de cuenta
        </button>
      )}
    </div>
  );
}

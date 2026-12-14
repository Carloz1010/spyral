import { getCurrentWindow } from "@tauri-apps/api/window";
import appLogo from "./assets/spyral-logo.svg";

/**
 * Spyral's own title bar, in place of the one Windows draws. Dragging it moves the window and a
 * double click maximizes it; closing only hides Spyral next to the clock.
 */
export function TitleBar({ onSettings }: { onSettings?: () => void }) {
  const window = getCurrentWindow();
  return (
    <header className="titlebar" data-tauri-drag-region>
      <img src={appLogo} alt="" />
      <span className="titlebar-name">Spyral</span>
      <span className="beta">Beta</span>
      <span className="titlebar-space" />
      {onSettings && (
        <button
          type="button"
          title="Configuración"
          aria-label="Configuración"
          onClick={onSettings}
        >
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M4 7h10M18 7h2M4 17h4M12 17h8" />
            <circle cx="16" cy="7" r="2" />
            <circle cx="10" cy="17" r="2" />
          </svg>
        </button>
      )}
      <button
        type="button"
        title="Minimizar"
        aria-label="Minimizar"
        onClick={() => void window.minimize()}
      >
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M6 12h12" />
        </svg>
      </button>
      <button
        type="button"
        className="titlebar-close"
        title="Cerrar (Spyral sigue junto al reloj)"
        aria-label="Cerrar"
        onClick={() => void window.close()}
      >
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <path d="M7 7l10 10M17 7L7 17" />
        </svg>
      </button>
    </header>
  );
}

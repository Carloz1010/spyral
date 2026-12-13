import { getCurrentWindow } from "@tauri-apps/api/window";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./App";
import { Selector } from "./Selector";
import { Settings } from "./Settings";
import "./fonts.css";
import "./styles.css";
import "./settings.css";

// All windows load this same page: the main one, the strip of src-tauri/src/selector.rs and the
// settings of src-tauri/src/tray.rs.
const label = getCurrentWindow().label;
const isSelector = label === "selector";

const root = document.getElementById("root");
if (root) {
  root.classList.toggle("selector-window", isSelector);
  createRoot(root).render(
    <StrictMode>
      {isSelector ? <Selector /> : label === "settings" ? <Settings /> : <App />}
    </StrictMode>,
  );
}

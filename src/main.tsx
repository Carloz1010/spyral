import { getCurrentWindow } from "@tauri-apps/api/window";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./App";
import { Selector } from "./Selector";
import "./fonts.css";
import "./styles.css";
import "./settings.css";

// Both windows load this same page: the main one (radio and settings) and the strip of
// src-tauri/src/selector.rs.
const label = getCurrentWindow().label;
const isSelector = label === "selector";

const root = document.getElementById("root");
if (root) {
  root.classList.toggle("selector-window", isSelector);
  createRoot(root).render(
    <StrictMode>
      {isSelector ? <Selector /> : <App />}
    </StrictMode>,
  );
}

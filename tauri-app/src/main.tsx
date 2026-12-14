import React from "react";
import ReactDOM from "react-dom/client";
import "@fontsource/inter/400.css";
import "@fontsource/inter/500.css";
import "@fontsource/inter/600.css";
import "@fontsource/inter/700.css";
import "@fontsource/plus-jakarta-sans/600.css";
import "@fontsource/plus-jakarta-sans/700.css";
import "@fontsource/plus-jakarta-sans/800.css";
import "@fontsource/jetbrains-mono/400.css";
import "@fontsource/jetbrains-mono/500.css";
import "@fontsource/jetbrains-mono/600.css";
import App from "./App";
import { api } from "./api";
import "./index.css";

declare global {
  interface Window {
    __SOFTIFY_OTA_LOADED__?: boolean;
  }
}

function mountBuiltin() {
  const root = document.getElementById("root");
  if (!root) return;
  ReactDOM.createRoot(root).render(
    <React.StrictMode>
      <App />
    </React.StrictMode>
  );
}

async function boot() {
  if (window.__SOFTIFY_OTA_LOADED__) {
    mountBuiltin();
    return;
  }

  // Schedule silent background OTA check 5s after startup
  setTimeout(() => {
    api
      .checkOtaUpdate()
      .then((res) => {
        if (res.update_available && res.ota_version) {
          window.dispatchEvent(
            new CustomEvent("softify:toast", {
              detail: `UI v${res.ota_version} ready — reload in Settings`,
            })
          );
        }
      })
      .catch(() => {});
  }, 5000);

  try {
    const status = await api.getOtaStatus();
    if (status.ota_active && status.entry_js) {
      window.__SOFTIFY_OTA_LOADED__ = true;
      let settled = false;
      const fallbackTimer = setTimeout(() => {
        if (!settled) {
          settled = true;
          mountBuiltin();
        }
      }, 2000);

      if (status.entry_css) {
        const link = document.createElement("link");
        link.rel = "stylesheet";
        link.href = `softify-ota://localhost/${status.entry_css}`;
        document.head.appendChild(link);
      }
      const script = document.createElement("script");
      script.type = "module";
      script.src = `softify-ota://localhost/${status.entry_js}`;
      script.onload = () => {
        settled = true;
        clearTimeout(fallbackTimer);
      };
      script.onerror = () => {
        if (!settled) {
          settled = true;
          clearTimeout(fallbackTimer);
          mountBuiltin();
        }
      };
      document.head.appendChild(script);
      return;
    }
  } catch {
    // Fall back cleanly to built-in UI
  }

  mountBuiltin();
}

boot();

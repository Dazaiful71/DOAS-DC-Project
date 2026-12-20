// "standard" carries the width axis as well as weight, for the condensed price figures.
import "@fontsource-variable/bricolage-grotesque/standard.css";
import "@fontsource-variable/instrument-sans";
import "./index.css";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { BrowserRouter } from "react-router-dom";
import { Toaster } from "sonner";
import { AuthProvider } from "./lib/auth";
import App from "./App";

const qc = new QueryClient({
  defaultOptions: { queries: { retry: (n, e) => n < 2 && !(e?.status >= 400 && e?.status < 500), refetchOnWindowFocus: false, staleTime: 5_000 } },
});

createRoot(document.getElementById("root")).render(
  <StrictMode>
    <QueryClientProvider client={qc}>
      <BrowserRouter>
        <AuthProvider>
          <App />
          <Toaster theme="dark" position="bottom-right" richColors closeButton
            toastOptions={{ style: { background: "#1c1530", border: "1px solid #3a2f5c", fontFamily: "var(--font-sans)" } }} />
        </AuthProvider>
      </BrowserRouter>
    </QueryClientProvider>
  </StrictMode>,
);

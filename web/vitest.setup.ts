import { vi } from "vitest";

// The pure helpers under test only touch these browser globals; a full DOM would be overkill.
const store = new Map<string, string>();
const media = { matches: false, addEventListener: () => {}, removeEventListener: () => {} };
vi.stubGlobal("localStorage", {
  getItem: (k: string) => store.get(k) ?? null,
  setItem: (k: string, v: string) => void store.set(k, v),
  removeItem: (k: string) => void store.delete(k),
  clear: () => store.clear(),
});
vi.stubGlobal("window", { matchMedia: () => media, dispatchEvent: () => true });
vi.stubGlobal("navigator", { languages: ["en-GB"], platform: "Test" });

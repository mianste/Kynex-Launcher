import { api, desktop } from "./bridge";

let indexMap = null;
let inflight = null;

function normalizeIndex(raw) {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return {};
  const next = {};
  for (const [game, rows] of Object.entries(raw)) {
    if (Array.isArray(rows)) next[game] = rows;
  }
  return next;
}

export function peekOptiFineVersions(game) {
  if (!game || !indexMap) return null;
  return indexMap[game] ?? [];
}

export function warmOptiFineIndex(force = false) {
  if (!desktop) return Promise.resolve({});
  if (!force && indexMap) return Promise.resolve(indexMap);
  if (!force && inflight) return inflight;
  const request = api("optifine_index", { force })
    .then((raw) => {
      indexMap = normalizeIndex(raw);
      return indexMap;
    })
    .finally(() => {
      if (inflight === request) inflight = null;
    });
  inflight = request;
  return request;
}

export async function getOptiFineVersions(game, force = false) {
  if (!desktop || !game) return [];
  if (!force && indexMap) return indexMap[game] ?? [];
  if (!force) {
    const loaded = await warmOptiFineIndex(false);
    return loaded[game] ?? [];
  }
  const loaded = await warmOptiFineIndex(true);
  return loaded[game] ?? [];
}

export function resetOptiFineCache() {
  indexMap = null;
  inflight = null;
}

import { api } from "../../lib/bridge";
import { CatalogCache } from "./catalogCache";
export const versionCatalog = new CatalogCache(async (query) => {
  const reply = await api("project_versions", query);
  return Array.isArray(reply) ? { versions: reply } : reply;
});
export const requirementsCatalog = new CatalogCache(
  (query) => api("resource_requirements", query),
  Date.now,
  5_000,
);

export async function loadFirstVersionPage(query) {
  const result = await versionCatalog.get(query);
  return result.refresh && !result.versions.length
    ? versionCatalog.get(query, true)
    : result;
}

export function preferredVersion(rows) {
  return rows.find((version) => version.compatible !== false)?.id || rows[0]?.id || "";
}

export function requirementsQuery(query, versionId, world) {
  return {
    id: query.id,
    directoryId: query.directoryId,
    kind: query.kind,
    project: query.project,
    name: query.name,
    source: query.source,
    curseforgeKey: query.curseforgeKey,
    versionId,
    world,
  };
}

export function versionQuery(project, params) {
  return {
    ...params,
    directoryId: params.directoryId || undefined,
    project: project.project_id,
    name: project.title || undefined,
    source: project.source || "modrinth",
    webOnly:
      (project.source === "curseforge" &&
        project.download_state === "closed") ||
      undefined,
    paged: true,
    withDependencies: true,
    preferCached: true,
    offset: 0,
  };
}

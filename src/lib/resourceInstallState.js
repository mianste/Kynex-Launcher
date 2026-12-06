export function resourceInstallKey(project, kind, target) {
  return JSON.stringify([
    kind,
    project.source || "modrinth",
    String(project.project_id ?? ""),
    kind === "modpacks" ? "" : target,
  ]);
}
export function hasResourceInstall(tasks, project, kind, target) {
  const projectId = String(project.project_id ?? "");
  return Object.values(tasks).some((task) => {
    const p = task.payload;
    return (
      task.action === "install_project" &&
      !task.finished &&
      !task.error &&
      String(p?.project ?? "") === projectId &&
      (p.source || "modrinth") === (project.source || "modrinth") &&
      p.kind === kind &&
      (kind === "modpacks" || p.id === target)
    );
  });
}

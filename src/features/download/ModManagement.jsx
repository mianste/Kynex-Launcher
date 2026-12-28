import { ChoiceInput } from "../../components/ui/LiquidInputs";
import { useCallback, useEffect, useState, useRef, useId } from "react";
import { Check, ChevronDown, CircleAlert, ListChecks, RefreshCw, TriangleAlert } from "lucide-react";
import { api, desktop, external, pickFile, saveFile } from "../../lib/bridge";
import { guarded, useStore } from "../../store";
import { useModUpdateState } from "../../lib/modUpdateState";
import { hasResourceInstall, resourceInstallKey, resourceInstallVariant } from "../../lib/resourceInstallState";
import { Button, Chip, OptionSelect, Modal, Badge } from "../../components/ui";
import { localizeProject } from "./modLocalization";
import { ResourceGallery } from "./ResourceGallery";
import { preferredVersion, requirementsCatalog, requirementsQuery, versionCatalog, versionQuery } from "./versionCatalog";
import "./resourceVersions.css";
const CURSEFORGE_SECTIONS = {
  mods: "mc-mods",
  resourcepacks: "texture-packs",
  shaderpacks: "shaders",
  datapacks: "data-packs",
  modpacks: "modpacks",
  worlds: "worlds",
};
export function ResourceVersionPicker({
  project,
  id,
  kind = "mods",
  label = "模组",
  gameFilter = "",
  loaderFilter = "",
  exactVersion,
  initialVersions,
  snapshot,
  world,
  parentName,
  openDependency,
  chooseWorld,
  targetControls,
  close,
  dismiss,
  install,
  pendingInstalls,
  installRevision = 0,
  openSchematic,
  viewInstall,
}) {
  const s = useStore();
  const map = kind === "worlds";
  const visualResource = kind === "shaderpacks" || kind === "resourcepacks";
  const [galleryFailed, GalleryFailed] = useState(false);
  const hasGallery = !!project.gallery?.length && !galleryFailed;
  const visualList = map || visualResource || hasGallery;
  const knownUnavailable =
    map &&
    project.source !== "curseforge" &&
    project.download_state === "closed"
      ? project.download_note || "此地图暂未提供可安装的文件。"
    : "";
  const query = versionQuery(project, {
    id,
    kind,
    game: gameFilter,
    loader: loaderFilter,
    directoryId: s.directoryId,
    curseforgeKey: s.settings.curseforgeKey,
    exactVersion,
  });
  const seed = knownUnavailable ? undefined : initialVersions ?? versionCatalog.peek(query);
  const versionGroup = useId();
  const [rows, R] = useState(snapshot?.rows ?? seed?.versions ?? []);
  const [selected, S] = useState(() => snapshot?.selected ?? preferredVersion(seed?.versions ?? []));
  const [nextOffset, Next] = useState(snapshot ? snapshot.nextOffset : seed?.nextOffset ?? null);
  const [busy, B] = useState(!snapshot && !seed && !knownUnavailable);
  const [moreBusy, MoreBusy] = useState(false);
  const [saving, Saving] = useState(false);
  const [saveError, SaveError] = useState("");
  const [error, E] = useState("");
  const [warning, Warning] = useState(seed?.warning ?? "");
  const [unavailable, Unavailable] = useState(
    knownUnavailable || seed?.unavailable || "",
  );
  const [manualDownload, ManualDownload] = useState(seed?.manualDownload);
  const [schematic, Schematic] = useState(seed?.schematic);
  const generation = useRef(0);
  const chosen = rows.find((v) => v.id === selected);
  const projectPage =
    project.page_url ||
    (project.source === "curseforge" &&
    project.slug &&
    CURSEFORGE_SECTIONS[kind]
      ? `https://www.curseforge.com/minecraft/${CURSEFORGE_SECTIONS[kind]}/${encodeURIComponent(project.slug)}`
      : undefined);
  const originalPage = map ? projectPage : undefined;
  const webOnlyChosen = !!chosen?.webOnly;
  const manualPage =
    manualDownload ||
    (webOnlyChosen && projectPage
      ? projectPage.replace(/\/$/, "") +
        "/files/" +
        encodeURIComponent(chosen.id)
      : undefined);
  const canDownload = !!chosen && !webOnlyChosen;
  const targetGame = map
    ? s.instances.find((instance) => instance.id === id)?.version
    : undefined;
  const mapVersionMismatch =
    targetGame &&
    !!chosen?.gameVersions?.length &&
    !chosen.gameVersions.includes(targetGame);
  const [requirementResult, Requirements] = useState();
  const [requirementRevision, RetryRequirements] = useState(0);
  const dependencyHeading = useRef(null);
  const dependencyHeadingId = useId();
  const requirementSummaryId = useId();
  const initialInstallRevision = useRef(installRevision);
  const [installing, Installing] = useState(false);
  const [installError, InstallError] = useState("");
  const versionInProgress = !!viewInstall && !!selected && (
    pendingInstalls?.get(resourceInstallKey(project, kind, id))?.has(resourceInstallVariant(selected, world)) ||
    hasResourceInstall(s.tasks, project, kind, id, selected, world)
  );
  const checkRequirements = desktop && !!chosen && chosen.compatible !== false &&
    !chosen.webOnly && !!id && kind !== "modpacks" && !map;
  const requirementQuery = checkRequirements ? requirementsQuery(query, chosen.id, world) : undefined;
  const installChanged = installRevision !== initialInstallRevision.current;
  const refreshRequirements = !!snapshot || requirementRevision > 0 || installChanged;
  const requirementKey = requirementQuery
    ? JSON.stringify([requirementQuery, requirementRevision, installChanged ? installRevision : 0])
    : "";
  const currentRequirements = requirementKey && requirementResult?.key === requirementKey ? requirementResult : undefined;
  const prepared = requirementQuery && !refreshRequirements ? requirementsCatalog.peek(requirementQuery) : undefined;
  const checkedRequirements = currentRequirements?.value ?? prepared;
  const declared = checkRequirements ? chosen.requiredDependencies ?? [] : [];
  const dependencies = checkedRequirements?.dependencies ?? declared;
  const notes = checkedRequirements?.notes ?? [];
  const requirementBusy = !!requirementKey && !checkedRequirements && !currentRequirements;
  const requirementError = currentRequirements?.error || "";
  const effectiveWebOnly = webOnlyChosen || !!checkedRequirements?.webOnly;
  const effectiveDownloadable = canDownload && !effectiveWebOnly;
  const canInstall = !busy && !saving && !installing && effectiveDownloadable &&
    chosen.compatible !== false && desktop && (kind === "modpacks" || !!id);
  const effectiveManualPage =
    manualPage || (effectiveWebOnly && projectPage ? projectPage : undefined);
  const isDependencyInstalling = (dependency) => {
    if (!dependency?.project_id) return false;
    const depProject = {
      project_id: dependency.project_id,
      source: dependency.source || project.source,
    };
    const depKinds = dependency.kind
      ? [dependency.kind]
      : kind === "mods"
        ? ["mods"]
        : [kind, "mods"];
    return depKinds.some(
      (depKind) =>
        hasResourceInstall(s.tasks, depProject, depKind, id) ||
        Boolean(pendingInstalls?.has(resourceInstallKey(depProject, depKind, id))),
    );
  };
  const dependencyRows = dependencies.map((dependency) => ({
    dependency,
    pending: !dependency.installed && isDependencyInstalling(dependency),
  })).sort((a, b) => Number(!!a.dependency.installed) - Number(!!b.dependency.installed) || Number(a.pending) - Number(b.pending));
  const missingRows = checkedRequirements
    ? dependencyRows.filter(({ dependency, pending: rowPending }) => !dependency.installed && !rowPending)
    : [];
  const missing = missingRows.length;
  const firstDownloadableMissing = missingRows.find(({ dependency }) => !dependency.unavailable)?.dependency;
  const pending = dependencyRows.filter((row) => row.pending).length;
  const allReady = checkedRequirements && dependencyRows.length > 0 && missing === 0 && pending === 0;
  const requirementTone = requirementError ? "error"
    : missing ? "missing"
    : requirementBusy ? "checking"
    : pending ? "pending"
    : allReady ? "ready" : "";
  const modRequirementSummary = kind === "mods" && (
    requirementError ? "无法确认必需前置模组" :
    requirementBusy ? (dependencies.length ? `正在核对 ${dependencies.length} 个必需前置模组的安装状态…` : "正在检查必需前置模组…") :
    missing ? `缺少 ${missing} 个必需前置模组` :
    pending ? `${pending} 个必需前置模组正在后台安装` :
    allReady ? `已满足全部 ${dependencyRows.length} 个必需前置模组` : ""
  );
  const requirementBadge = requirementError ? "检查失败"
    : missing ? `缺少 ${missing} 项`
    : requirementBusy ? "核对前置中"
    : pending ? `安装中 ${pending}`
    : allReady ? "前置已就绪" : "";
  const RequirementIcon = missing ? TriangleAlert : requirementError ? CircleAlert : allReady ? Check : ListChecks;
  const retryRequirements = () => RetryRequirements((n) => n + 1);
  const showRequirements = () => {
    dependencyHeading.current?.focus({ preventScroll: true });
    dependencyHeading.current?.scrollIntoView({ block: "nearest" });
  };
  const capture = () => ({ rows, selected, nextOffset });
  const showDependency = (dependency) => {
    if (kind === "datapacks" && dependency.kind === "datapacks" && !world && chooseWorld) chooseWorld(capture());
    else if (openDependency && !openDependency(dependency, capture())) InstallError("此资源的前置相互依赖，无法打开下载。");
  };
  useEffect(() => {
    if (!requirementKey) return;
    let live = true;
    void requirementsCatalog.get(requirementQuery, refreshRequirements)
      .then((v) => {
        if (live) Requirements({ key: requirementKey, value: v });
      })
      .catch((e) => {
        if (live) Requirements({ key: requirementKey, error: String(e) });
      });
    return () => {
      live = false;
    };
  }, [requirementKey, refreshRequirements]);
  async function loadPage(offset, token = generation.current, force = false) {
    if (offset === 0) B(force || !versionCatalog.peek(query));
    else MoreBusy(true);
    E("");
    try {
      const reply = await versionCatalog.get({ ...query, offset }, force);
      if (token !== generation.current) return;
      const values = reply.versions;
      R((previous) => [
        ...new Map(
          [...(offset ? previous : []), ...values].map((v) => [v.id, v]),
        ).values(),
      ]);
      Next(reply.nextOffset ?? null);
      if (offset === 0 || reply.warning) Warning(reply.warning ?? "");
      if (offset === 0) {
        Unavailable(reply.unavailable ?? "");
        ManualDownload(reply.manualDownload);
        Schematic(reply.schematic);
      }
      if (offset === 0) S((current) => values.some((v) => v.id === current) ? current : preferredVersion(values));
      else S((current) => current || preferredVersion(values));
      if (reply.refresh) {
        void versionCatalog.get({ ...query, offset }, true).then((fresh) => {
          if (token !== generation.current) return;
          if (fresh.warning) Warning(fresh.warning);
          if (offset === 0 && !values.length && fresh.versions.length) {
            R(fresh.versions);
            S(preferredVersion(fresh.versions));
            Next(fresh.nextOffset ?? null);
          }
          // Preserve versions and selection while this dialog is open. The refreshed list is cached for the next opening.
        }).catch(() => {});
      }
    } catch (e) {
      if (token === generation.current) E(String(e));
    } finally {
      if (token === generation.current) {
        B(false);
        MoreBusy(false);
      }
    }
  }
  useEffect(() => {
    const token = ++generation.current;
    if (snapshot) return () => { generation.current++; };
    const cached = knownUnavailable ? undefined : initialVersions ?? versionCatalog.peek(query);
    R(cached?.versions ?? []);
    S(preferredVersion(cached?.versions ?? []));
    Next(cached?.nextOffset ?? null);
    Warning(cached?.warning ?? "");
    Unavailable(knownUnavailable || cached?.unavailable || "");
    ManualDownload(cached?.manualDownload);
    Schematic(cached?.schematic);
    SaveError("");
    MoreBusy(false);
    if (knownUnavailable) {
      B(false);
      E("");
    } else if (!cached || cached.refresh) {
      void loadPage(0, token);
    } else {
      E("");
      B(false);
    }
    return () => {
      generation.current++;
    };
  }, [
    id,
    kind,
    knownUnavailable,
    project.project_id,
    project.source,
    gameFilter,
    loaderFilter,
    exactVersion,
    s.settings.curseforgeKey,
    s.directoryId,
  ]);
  async function saveSelected() {
    if (!chosen || !canDownload || saving) return;
    Saving(true);
    SaveError("");
    try {
      const path = await saveFile(
        chosen.filename ||
          `${project.slug || "resource"}.${kind === "mods" ? "jar" : "zip"}`,
      );
      if (!path) return;
      await api("download_resource_file", {
        id: id || undefined,
        source: project.source,
        project: project.project_id,
        versionId: chosen.id,
        kind,
        path,
        name: chosen.filename || project.title,
        curseforgeKey: s.settings.curseforgeKey,
      });
    } catch (e) {
      SaveError(String(e));
    } finally {
      Saving(false);
    }
  }
  async function importMapArchive() {
    if (!id || saving) return;
    Saving(true);
    SaveError("");
    try {
      const path = await pickFile([
        { name: "地图压缩包", extensions: ["zip", "rar", "7z"] },
      ]);
      if (!path) return;
      await api("install_map", {
        id,
        source: "file",
        path,
        name: project.title,
      });
      close();
    } catch (e) {
      SaveError(String(e));
    } finally {
      Saving(false);
    }
  }
  const dependencyDock = (requirementBusy || requirementError || dependencies.length > 0) ? (
    <section
      className="resource-dep-dock"
      aria-labelledby={dependencyHeadingId}
      data-tone={requirementTone || (requirementBusy ? "checking" : "neutral")}
      data-missing={!!missing}
    >
      <div className="resource-dep-dock-top">
        <span className="resource-dep-beacon" aria-hidden="true">
          {requirementBusy ? <RefreshCw className="spin" size={18} /> : <RequirementIcon size={18} />}
        </span>
        <div className="resource-dep-dock-copy" id={requirementSummaryId} role="status">
          <div className="resource-dep-dock-headline">
            <h3 id={dependencyHeadingId} ref={dependencyHeading} tabIndex={-1}>
              {requirementError
                ? "前置检查失败"
                : requirementBusy
                  ? (dependencies.length ? `正在核对 ${dependencies.length} 个必需前置…` : "正在检查必需前置…")
                  : missing
                    ? `缺少 ${missing} 个必需前置`
                    : pending
                      ? `${pending} 个必需前置正在后台安装`
                      : allReady
                        ? `必需前置已就绪（${dependencyRows.length} 项）`
                        : `此版本的必需前置（${dependencies.length} 项）`}
            </h3>
            {requirementBadge && (
              <span className="resource-dep-tag" data-tone={requirementTone || "checking"}>
                {requirementBadge}
              </span>
            )}
          </div>
          <p className="resource-dep-dock-sub">
            {requirementError
              ? requirementError
              : requirementBusy
                ? "正在比对当前实例已安装文件与版本依赖关系…"
                : missing
                  ? "缺少必需前置可能导致游戏无法启动或功能失效，建议先一键补齐。"
                  : pending
                    ? "前置正在后台安装，现在就可以直接安装此版本。"
                    : allReady
                      ? "当前实例已安装匹配版本的前置，可以直接安装。"
                      : "以下前置为运行此版本所必需。"}
          </p>
        </div>
        <div className="resource-dep-dock-cta">
          {requirementError ? (
            <Button onClick={retryRequirements}>重新检查</Button>
          ) : missing > 0 && firstDownloadableMissing && openDependency ? (
            <Button
              className="resource-dep-cta-btn"
              disabled={installing}
              onClick={() => showDependency(firstDownloadableMissing)}
            >
              {missing === 1 ? "立即下载前置" : `去补齐前置 (${missing})`}
            </Button>
          ) : null}
        </div>
      </div>
      {!!dependencies.length && (
        <ul className="resource-dep-rail">
          {dependencyRows.map(({ dependency: d, pending: dependencyInstalling }, index) => {
            const status = dependencyInstalling ? "pending" : !checkedRequirements ? "checking" : d.installed ? "installed" : "missing";
            const statusLabel = {
              pending: "后台安装中",
              checking: requirementBusy ? "核对中…" : "待确认",
              installed: "已安装",
              missing: d.unavailable ? "暂无匹配版本" : "未安装",
            }[status];
            const kindLabel = { mods: "模组", resourcepacks: "资源包", shaderpacks: "光影", datapacks: "数据包" }[d.kind];
            return (
              <li className="resource-dep-chip" data-status={status} key={`${d.project_id}:${d.versionId || index}`}>
                <span className="resource-dep-chip-icon" aria-hidden="true">
                  {(status === "checking" || status === "pending") && <RefreshCw className="spin" size={14} />}
                  {status === "installed" && <Check size={14} />}
                  {status === "missing" && <TriangleAlert size={14} />}
                </span>
                <div className="resource-dep-chip-body">
                  <strong>{d.name || `前置项目 ${d.project_id || d.versionId || ""}`}</strong>
                  <span className="resource-dep-chip-meta">
                    <em className="resource-dep-chip-state">{statusLabel}</em>
                    {kindLabel && <span>· {kindLabel}</span>}
                  </span>
                  {status === "missing" && d.unavailable && d.unavailableReason && (
                    <small>{d.unavailableReason}</small>
                  )}
                </div>
                {checkedRequirements && !d.installed && !d.unavailable && openDependency && (
                  <Button
                    className={dependencyInstalling ? "resource-dep-chip-btn" : "resource-dep-chip-btn primary-warn"}
                    disabled={installing}
                    onClick={() => showDependency(d)}
                  >
                    {dependencyInstalling ? "查看" : "下载前置"}
                  </Button>
                )}
                {checkedRequirements && d.unavailable && d.pageUrl && (
                  <Button className="resource-dep-chip-btn" disabled={installing} onClick={() => guarded(() => external(d.pageUrl))}>
                    原页
                  </Button>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </section>
  ) : null;
  const requirementContent = (
    <>
      {webOnlyChosen && (
        <div className="notice" role="status">
          {chosen.webOnlyReason || "作者未开放第三方下载"}
          ，无法通过启动器直接下载，可前往原下载页获取后手动放入对应文件夹。
        </div>
      )}
      {visualList && !!notes.length && <h4>使用提示</h4>}
      {notes.map((note, index) => (
        <p className="notice" key={index}>
          {note}
        </p>
      ))}
      {chosen?.compatible === false && (
        <div className="notice" role="status">
          此版本与当前实例不兼容，仍可另存为。安装时请先选择匹配的目标实例。
        </div>
      )}
    </>
  );
  const gameVersions = [...new Set(chosen?.gameVersions || [])].sort((a, b) =>
    b.localeCompare(a, undefined, { numeric: true }),
  );
  const releaseLabel = (v) =>
    v.type === "release"
      ? "正式版"
      : v.type === "beta"
        ? "测试版 Beta"
        : "开发版 Alpha";
  return (
    <Modal
      title={
        parentName
          ? `下载前置 ${localizeProject(project).name}`
          : visualResource
          ? `选择${kind === "shaderpacks" ? "光影" : "材质包"}版本`
          : `选择 ${localizeProject(project).name} 的版本`
      }
      className={[
        visualList && `resource-version-modal${hasGallery ? "" : " without-preview"}`,
        kind === "mods" && "resource-mod-picker",
      ].filter(Boolean).join(" ")}
      onClose={dismiss ?? close}
      closeDisabled={installing}
      footer={
        <>
          {(missing > 0 || requirementBusy || requirementError) && (
            <button
              type="button"
              className="resource-footer-dep-pill"
              data-tone={requirementTone}
              onClick={requirementError ? retryRequirements : showRequirements}
            >
              {requirementBusy ? <RefreshCw className="spin" size={14} aria-hidden="true" /> : <RequirementIcon size={14} aria-hidden="true" />}
              <span>
                {requirementError
                  ? "前置检查失败 · 点击重试"
                  : requirementBusy
                    ? "正在核对前置…"
                    : `缺少 ${missing} 项必需前置 · 点击查看`}
              </span>
            </button>
          )}
          <Button disabled={saving || installing} onClick={close}>
            {parentName ? `返回 ${parentName}` : "取消"}
          </Button>
          {originalPage && (
            <Button onClick={() => guarded(() => external(originalPage))}>
              查看原页
            </Button>
          )}
          {schematic && openSchematic ? (
            <Button primary onClick={() => openSchematic(schematic)}>
              前往投影下载
            </Button>
          ) : map && !busy && !effectiveDownloadable && (effectiveManualPage || unavailable) ? (
            <>
              {effectiveManualPage && (
                <Button onClick={() => guarded(() => external(effectiveManualPage))}>
                  打开下载页
                </Button>
              )}
              <Button
                primary
                busy={saving}
                disabled={!id}
                onClick={() => void importMapArchive()}
              >
                导入地图压缩包
              </Button>
            </>
          ) : !map && !busy && effectiveWebOnly && effectiveManualPage ? (
            <Button primary onClick={() => guarded(() => external(effectiveManualPage))}>
              打开下载页
            </Button>
          ) : (
            <>
              <Button
                busy={saving}
                disabled={busy || installing || !effectiveDownloadable}
                onClick={() => void saveSelected()}
              >
                另存为
              </Button>
              <Button
                primary
                busy={installing}
                disabled={!versionInProgress && !canInstall}
                aria-describedby={modRequirementSummary ? requirementSummaryId : undefined}
                onClick={async () => {
                  if (versionInProgress) {
                    viewInstall();
                    return;
                  }
                  if (!viewInstall) Installing(true);
                  InstallError("");
                  try { await install(selected); }
                  catch (error) { InstallError(String(error).replace(/^Error: /, "")); }
                  finally { if (!viewInstall) Installing(false); }
                }}
              >
                {versionInProgress ? "查看下载任务" : kind === "datapacks" && !world ? "下一步：选择存档" : "安装此版本"}
              </Button>
            </>
          )}
        </>
      }
    >
      {targetControls}
      {world && <p>目标存档 {world}</p>}
      {versionInProgress && <p className="notice" role="status">此版本正在后台安装。</p>}
      {installError && <p className="notice error" role="alert">{installError}</p>}
      {warning && (
        <p className="notice" role="status">
          {warning}
        </p>
      )}
      {saveError && (
        <p className="notice error" role="alert">
          {saveError}
        </p>
      )}
      {visualList ? (
        <div className="resource-version-picker">
          <div className="resource-version-intro">
            <h3>{localizeProject(project).name}</h3>
            <p>
              {[
                gameFilter ? `Minecraft ${gameFilter}` : "全部游戏版本",
                loaderFilter,
                project.source === "curseforge"
                  ? "CurseForge"
                  : project.source === "pixelmap"
                    ? "像素茶艺"
                    : "Modrinth",
              ]
                .filter(Boolean)
                .join(" · ")}
            </p>
          </div>
          {dependencyDock}
          <div
            className={`resource-version-columns resource-version-enter${map && !chosen ? " map-version-empty" : ""}${hasGallery ? "" : " without-gallery"}`}
          >
            <section
              className="resource-version-catalogue"
              aria-label="可下载版本"
            >
              <div className="resource-version-list-heading">
                <h4>版本列表</h4>
                {!unavailable && <span>已加载 {rows.length} 个版本</span>}
              </div>
              {busy && <p role="status">正在获取版本…</p>}
              {error && (
                <div className="notice error">
                  {error}
                  <Button
                    disabled={busy || moreBusy}
                    onClick={() =>
                      void loadPage(nextOffset ?? 0, generation.current, true)
                    }
                  >
                    重试获取
                  </Button>
                </div>
              )}
              {!busy && !rows.length && !error && nextOffset === null && (
                <p className={unavailable ? "notice" : undefined} role="status">
                  {unavailable ||
                    (map
                      ? "当前筛选下暂无可下载的地图文件。"
                      : "没有符合条件的版本，请返回下载页调整筛选。")}
                </p>
              )}
              {!!rows.length && (
                <div
                  className="resource-version-list"
                  role="radiogroup"
                  aria-label={`${label}版本`}
                >
                  {rows.map((v) => (
                    <label className="resource-version-row" key={v.id}>
                      <ChoiceInput
                        type="radio"
                        name={versionGroup}
                        value={v.id}
                        checked={selected === v.id}
                        onChange={() => S(v.id)}
                      />
                      <span className="resource-version-row-copy">
                        <strong>{v.name || v.number}</strong>
                        <span className="resource-version-row-meta">
                          <span>{releaseLabel(v)}</span>
                          {v.webOnly && <span>{v.webOnlyReason || "官网提供下载"}</span>}
                          {v.date && (
                            <time dateTime={v.date}>{v.date.slice(0, 10)}</time>
                          )}
                          {!!v.loaders?.length && (
                            <span>{v.loaders.join(" / ")}</span>
                          )}
                        </span>
                      </span>
                    </label>
                  ))}
                </div>
              )}
              {!busy && nextOffset !== null && (
                <Button
                  busy={moreBusy}
                  onClick={() => void loadPage(nextOffset)}
                >
                  加载更多历史版本
                </Button>
              )}
            </section>
            {(!map || chosen) && (
              <aside
                className="resource-version-detail"
                aria-label="所选版本信息"
              >
                {chosen ? (
                  <>
                    <h4>版本信息</h4>
                    <dl>
                      <div>
                        <dt>发布类型</dt>
                        <dd>{releaseLabel(chosen)}</dd>
                      </div>
                      <div>
                        <dt>发布时间</dt>
                        <dd>{chosen.date?.slice(0, 10) || "未标注"}</dd>
                      </div>
                      {chosen.fileSource && (
                        <div>
                          <dt>文件来源</dt>
                          <dd>{chosen.fileSource}</dd>
                        </div>
                      )}
                      {!!chosen.loaders?.length && (
                        <div>
                          <dt>
                            {kind === "shaderpacks" ? "光影加载器" : "适用环境"}
                          </dt>
                          <dd>{chosen.loaders.join(" / ")}</dd>
                        </div>
                      )}
                    </dl>
                    <div className="resource-version-requirements">
                      {requirementContent}
                      {mapVersionMismatch && (
                        <p className="notice" role="status">
                          当前实例是 Minecraft {targetGame}
                          ，作者标注的支持版本未包含它。
                        </p>
                      )}
                    </div>
                    <div className="resource-version-games">
                      <h4>支持的游戏版本</h4>
                      <p>
                        {gameVersions.length
                          ? gameVersions.length <= 3
                            ? gameVersions.join("、")
                            : `${gameFilter && gameVersions.includes(gameFilter) ? gameFilter : gameVersions.slice(0, 2).join("、")} 等 ${gameVersions.length} 个版本`
                          : "作者未标注"}
                      </p>
                      {gameVersions.length > 3 && (
                        <details className="resource-version-games-more">
                          <summary>
                            <span>查看全部游戏版本</span>
                            <ChevronDown
                              size={14}
                              className="resource-version-chevron"
                              aria-hidden="true"
                            />
                          </summary>
                          <p>{gameVersions.join("、")}</p>
                        </details>
                      )}
                    </div>
                    {chosen.filename && (
                      <div className="resource-version-file">
                        <h4>下载文件</h4>
                        <p>{chosen.filename}</p>
                      </div>
                    )}
                  </>
                ) : (
                  <p>选择版本后查看支持信息和必需前置。</p>
                )}
              </aside>
            )}
            {hasGallery && (
              <ResourceGallery
                key={`${project.source}:${project.project_id}`}
                images={project.gallery ?? []}
                onUnavailable={() => GalleryFailed(true)}
              />
            )}
          </div>
        </div>
      ) : (
        <div className="resource-version-simple resource-version-enter">
          {dependencyDock}
          <p>请选择要安装的版本。</p>
          {(gameFilter || loaderFilter) && (
            <p className="muted">
              下载页已选：
              {[gameFilter && `Minecraft ${gameFilter}`, loaderFilter]
                .filter(Boolean)
                .join(" · ")}
            </p>
          )}
          {busy && <p role="status">正在获取版本…</p>}
          {error && (
            <div className="notice error">
              {error}
              <Button
                disabled={busy || moreBusy}
                onClick={() =>
                  void loadPage(nextOffset ?? 0, generation.current, true)
                }
              >
                重试获取
              </Button>
            </div>
          )}
          {!busy && !rows.length && !error && nextOffset === null && (
            <p>没有符合筛选条件的版本，请返回下载页调整筛选。</p>
          )}
          {requirementContent}
          {!!rows.length && rows.length > 1 && (
            <>
              <p className="muted">
                已加载 {rows.length} 个版本
                {nextOffset !== null ? "，还有更多历史版本" : ""}
              </p>
              <OptionSelect
                label={`${label}版本`}
                value={selected}
                onChange={S}
                options={rows.map((v) => ({
                  value: v.id,
                  label: `${v.name || v.number} · ${v.type === "release" ? "正式版" : v.type === "beta" ? "测试版" : "开发版"}`,
                  hint: [
                    v.gameVersions?.join(", ") || v.number,
                    v.loaders?.join(" / "),
                    v.date?.slice(0, 10),
                    v.compatible === false ? "不兼容当前实例" : "",
                  ]
                    .filter(Boolean)
                    .join(" · "),
                }))}
              />
            </>
          )}
          {rows.length === 1 && (
            <div className="single-version" role="status">
              <div className="single-version-copy">
                <strong>{rows[0].name || rows[0].number}</strong>
                <span className="single-version-meta">
                  {rows[0].date && (
                    <time dateTime={rows[0].date}>
                      {rows[0].date.slice(0, 10)}
                    </time>
                  )}
                  {!!rows[0].gameVersions?.length && (
                    <span>{rows[0].gameVersions.slice(0, 3).join("、")}</span>
                  )}
                  {!!rows[0].loaders?.length && (
                    <span>{rows[0].loaders.join(" / ")}</span>
                  )}
                  {rows[0].compatible === false && (
                    <span className="single-version-warn">不兼容当前实例</span>
                  )}
                </span>
              </div>
              <Badge tone="ok">唯一可用版本 · 已选中</Badge>
            </div>
          )}
          {!busy && nextOffset !== null && (
            <Button busy={moreBusy} onClick={() => void loadPage(nextOffset)}>
              加载更多历史版本
            </Button>
          )}
        </div>
      )}
    </Modal>
  );
}
export function DataPackWorldPicker({
  project,
  id,
  targetName,
  close,
  dismiss,
  install,
  confirmLabel = "安装到所选存档",
}) {
  const [worlds, Worlds] = useState([]);
  const [world, World] = useState("");
  const [error, E] = useState("");
  const [installError, InstallError] = useState("");
  const [busy, B] = useState(true);
  const [installing, Installing] = useState(false);
  const [revision, Refresh] = useState(0);
  useEffect(() => {
    const refreshOnFocus = () => {
      if (!installing) Refresh((value) => value + 1);
    };
    window.addEventListener("focus", refreshOnFocus);
    return () => window.removeEventListener("focus", refreshOnFocus);
  }, [installing]);
  useEffect(() => {
    let live = true;
    E("");
    B(true);
    if (!id) {
      B(false);
      return;
    }
    void api("datapack_worlds", { id })
      .then((v) => {
        if (!live) return;
        Worlds(v);
        World((previous) =>
          v.some((entry) => entry.name === previous)
            ? previous
            : v.length === 1
              ? v[0].name
              : "",
        );
      })
      .catch((e) => {
        if (live) E(String(e));
      })
      .finally(() => {
        if (live) B(false);
      });
    return () => {
      live = false;
    };
  }, [id, revision]);
  async function installSelected() {
    if (!world || busy || error || installing) return;
    Installing(true);
    InstallError("");
    try {
      await install(world);
    } catch (error) {
      InstallError(String(error).replace(/^Error: /, ""));
    } finally {
      Installing(false);
    }
  }
  const cancel = useCallback(() => {
    if (!installing) close();
  }, [close, installing]);
  const exit = useCallback(() => {
    if (!installing) (dismiss ?? close)();
  }, [close, dismiss, installing]);
  return (
    <Modal
      title={`安装 ${localizeProject(project).name}`}
      onClose={exit}
      closeDisabled={installing}
      footer={
        <>
          <Button disabled={installing} onClick={cancel}>
            取消
          </Button>
          <Button
            primary
            busy={installing}
            disabled={!world || busy || !!error}
            onClick={() => void installSelected()}
          >
            {confirmLabel}
          </Button>
        </>
      }
    >
      <div className="spread">
        <p>目标实例 {targetName}</p>
        <Button
          disabled={!id || busy || installing}
          onClick={() => Refresh((value) => value + 1)}
        >
          <RefreshCw size={14} /> 刷新存档
        </Button>
      </div>
      {busy ? (
        <p role="status">正在读取存档…</p>
      ) : error ? (
        <div className="notice error">{error}</div>
      ) : worlds.length ? (
        <OptionSelect
          label="数据包目标存档"
          value={world}
          disabled={installing}
          onChange={(name) => {
            World(name);
            InstallError("");
          }}
          options={[
            { value: "", label: "请选择存档", disabled: true },
            ...worlds.map((w) => ({ value: w.name, label: w.name })),
          ]}
        />
      ) : (
        <p>
          {id
            ? "当前实例没有可选存档。请保存退出世界后刷新，或返回更换目标实例。"
            : "请先在下载页选择目标实例。"}
        </p>
      )}
      {installError && (
        <p className="notice error" role="alert">
          {installError}
        </p>
      )}
    </Modal>
  );
}
export function ModUpdates({
  id,
  refresh,
  revision = "",
  resources,
  resourcesReady = true,
  filter,
  onFilterChange: Filter,
  disabled = false,
  children,
}) {
  const s = useStore();
  const [mode, M] = useState("manual");
  const [rows, R] = useState(
    () => useModUpdateState.getState().byId[id]?.rows ?? null,
  );
  const [checking, Checking] = useState(
    () => useModUpdateState.getState().byId[id]?.checking ?? false,
  );
  const [pendingFiles, setPendingFiles] = useState(null);
  const applying = pendingFiles !== null;
  const [error, E] = useState("");
  const [scanError, ScanError] = useState(
    () => useModUpdateState.getState().byId[id]?.error ?? "",
  );
  const [summary, S] = useState("");
  const [scanRevision, ScanAgain] = useState(0);
  const scan = useRef(0);
  const nativeScan = useRef(false);
  const lastRevision = useRef(null);
  const busy = checking || applying || disabled;
  const byFile = new Map((rows || []).map((r) => [r.file, r]));
  const available = resources.filter(
    (r) => r.enabled && byFile.get(r.name)?.status === "update",
  ).length;
  const uncertain = resources.filter(
    (r) =>
      r.enabled &&
      (!byFile.has(r.name) ||
        ["error", "unknown"].includes(byFile.get(r.name).status) ||
        byFile.get(r.name).partial),
  ).length;
  useEffect(() => {
    let retry;
    nativeScan.current = false;
    const receive = () => {
      const state = useModUpdateState.getState().byId[id];
      if (!state) return;
      ++scan.current;
      clearTimeout(retry);
      nativeScan.current = state.checking;
      Checking(nativeScan.current);
      ScanError(state.error);
      R(state.rows);
      if (
        !state.checking &&
        (state.error ||
          state.rows?.some((r) => r.status === "error" || r.partial))
      )
        retry = window.setTimeout(() => ScanAgain((n) => n + 1), 60_000);
    };
    receive();
    const stop = useModUpdateState.subscribe((state, previous) => {
      if (state.byId[id] !== previous.byId[id]) receive();
    });
    return () => {
      stop();
      clearTimeout(retry);
    };
  }, [id]);
  useEffect(() => {
    let live = true;
    const saved = useModUpdateState.getState().byId[id];
    R(saved?.rows ?? null);
    Checking(saved?.checking ?? false);
    ScanError(saved?.error ?? "");
    S("");
    Filter("all");
    if (desktop)
      void api("mod_update_mode", { id })
        .then((v) => {
          if (live) M(v.mode);
        })
        .catch((e) => {
          if (live) E(String(e));
        });
    return () => {
      live = false;
    };
  }, [id]);
  useEffect(() => {
    // Reuse startup/download scans. A newly created instance may not have one yet.
    if (!resourcesReady) return;
    const changed =
      lastRevision.current?.id === id &&
      lastRevision.current.revision !== revision;
    lastRevision.current = { id, revision };
    const saved = useModUpdateState.getState().byId[id];
    const needsInitialScan = revision && !saved?.checking && !saved?.rows && !saved?.error;
    if (!changed && !scanRevision && !needsInitialScan) return;
    const serial = ++scan.current;
    if (!desktop || applying || nativeScan.current) return;
    Checking(true);
    ScanError("");
    const timer = window.setTimeout(() => {
      if (nativeScan.current || scan.current !== serial) return;
      void api("check_mod_updates", {
        id,
        curseforgeKey: s.settings.curseforgeKey,
      })
        .then((value) => {
          if (scan.current !== serial) return;
          useModUpdateState.getState().receive({
            id,
            generation: useModUpdateState.getState().byId[id]?.generation ?? 0,
            status: "done",
            rows: value,
          });
        })
        .catch((e) => {
          if (scan.current === serial) {
            useModUpdateState.getState().receive({
              id,
              generation:
                useModUpdateState.getState().byId[id]?.generation ?? 0,
              status: "error",
              error: String(e),
            });
          }
        })
        .finally(() => {
          if (scan.current === serial) Checking(false);
        });
    }, 250);
    return () => {
      clearTimeout(timer);
      ++scan.current;
    };
  }, [
    id,
    revision,
    resourcesReady,
    scanRevision,
    s.settings.curseforgeKey,
    applying,
  ]);
  async function update(files) {
    if (busy) return;
    setPendingFiles(files ?? []);
    S("");
    E("");
    try {
      const v = await api("update_mods", {
        id,
        files,
        curseforgeKey: s.settings.curseforgeKey,
      });
      S(
        v.updated
          ? `已更新 ${v.updated} 个模组，旧版本已永久删除。`
          : "暂无需要安装的兼容更新。",
      );
      await refresh();
    } catch (e) {
      E(String(e));
      await refresh().catch(() => {});
    } finally {
      setPendingFiles(null);
      ScanAgain((n) => n + 1);
    }
  }
  return (
    <div className="mod-update-manager" data-applying={applying || undefined}>
      <div className="mod-update-toolbar">
        <div>
          <h3>模组更新</h3>
          <p role="status">
            {applying
              ? "正在更新模组…"
              : checking && !rows?.length
                ? "正在自动检测模组版本…"
                : scanError
                  ? "检测暂未完成，将自动重试"
                  : rows
                    ? `已自动检测 · ${available} 个可更新${rows.some((r) => r.cached) ? " · 含缓存结果" : ""}`
                    : "等待自动检测"}
          </p>
        </div>
        <div className="actions">
          <OptionSelect
            label="更新方式"
            value={mode}
            disabled={!desktop || busy}
            options={[
              { value: "manual", label: "手动更新" },
              { value: "auto", label: "启动前自动更新" },
            ]}
            onChange={(value) => {
              void api("mod_update_mode", { id, mode: value })
                .then(() => M(value))
                .catch((e) => E(String(e)));
            }}
          />
          <Button
            primary
            disabled={!available || busy}
            busy={applying && !pendingFiles.length}
            onClick={() => void update()}
          >
            更新全部{available ? ` (${available})` : ""}
          </Button>
        </div>
      </div>
      <div className="mod-update-filters" role="group" aria-label="模组状态" data-fixed-ink>
        {[
          ["all", "全部", resources.length],
          ["enabled", "已启用", resources.filter((r) => r.enabled).length],
          ["disabled", "已停用", resources.filter((r) => !r.enabled).length],
          ["update", "可更新", available],
          ["unknown", "待确认", uncertain],
        ].map(([value, title, count]) => (
          <Chip
            key={value}
            active={filter === value}
            onClick={() => Filter(String(value))}
          >
            {title} {count}
          </Chip>
        ))}
      </div>
      {mode === "auto" && (
        <p className="mod-update-note">
          启动前自动检测并更新。每个模组校验通过后会永久替换旧版本，更新失败时暂停本次启动。
        </p>
      )}
      {(error || scanError) && (
        <p className="notice error" role="alert">
          {error || scanError}
        </p>
      )}
      {summary && (
        <p className="mod-update-summary" role="status">
          {summary}
        </p>
      )}
      {children({ byFile, busy, applying, pendingFiles, checking, filter, update })}
    </div>
  );
}

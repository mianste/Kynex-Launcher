import { useCallback, useEffect, useState } from "react";
import {
  ClipboardPaste,
  Cpu,
  Download,
  ExternalLink,
  FolderOpen,
  Gauge,
  Info,
  RefreshCw,
  RotateCcw,
  Trash2,
  X,
  Zap,
} from "lucide-react";
import { Badge, Button, Card, Input, Switch } from "../../components/ui";
import {
  api,
  desktop,
  onToolboxDownload,
  pickFile,
} from "../../lib/bridge";
import {
  clampDownloadThreads,
  downloadProgressPercent,
  formatBytes,
  formatEta,
  formatSpeed,
  memoryTone,
  validateDownloadUrl,
} from "../../lib/toolboxFormat";
import { useShallow } from "zustand/react/shallow";
import { guarded, useStore } from "../../store";
import "./toolbox.css";

const THREAD_PRESETS = [8, 16, 32, 64];
const AUTO_THRESHOLDS = [75, 80, 85, 90];

function taskStatusBadge(task) {
  switch (task.status) {
    case "probing":
      return { label: "正在看文件大小…", tone: "" };
    case "downloading":
      return {
        label: task.multiThread
          ? `${task.activeThreads ?? 0} / ${task.configuredThreads} 路`
          : task.configuredThreads > 1 ? "来源不支持分段，单路下载" : "单路下载",
        tone: "ok",
      };
    case "error":
      return { label: "没下成功", tone: "bad" };
    default:
      return { label: task.status || "等着下", tone: "" };
  }
}

function shouldDisplayTask(task) {
  return (
    task?.status === "probing" ||
    task?.status === "downloading" ||
    task?.status === "error"
  );
}

export function Toolbox() {
  const s = useStore(
    useShallow((state) => ({
      settings: state.settings,
      updateSettings: state.updateSettings,
      notify: state.notify,
      addCompletions: state.addCompletions,
    })),
  );
  const [url, setUrl] = useState("");
  const [customFilename, setCustomFilename] = useState("");
  const [saveDir, setSaveDir] = useState(
    () => s.settings.toolboxDownloadDir || "",
  );
  const threads = clampDownloadThreads(s.settings.toolboxThreads ?? s.settings.threads, 16);
  const [emptyThreads, setEmptyThreads] = useState(false);
  const setThreads = (value) => s.updateSettings({ toolboxThreads: clampDownloadThreads(value, 1) });
  const [urlError, setUrlError] = useState("");
  const [starting, setStarting] = useState(false);
  const [tasks, setTasks] = useState([]);

  const [memory, setMemory] = useState(null);
  const [refreshingMemory, setRefreshingMemory] = useState(false);
  const [optimizing, setOptimizing] = useState(false);

  const upsertTask = useCallback((incoming) => {
    if (!incoming?.id) return;
    setTasks((prev) => {
      if (!shouldDisplayTask(incoming)) {
        return prev.filter((item) => item.id !== incoming.id);
      }
      const index = prev.findIndex((item) => item.id === incoming.id);
      if (index === -1) return [incoming, ...prev];
      const next = [...prev];
      next[index] = { ...next[index], ...incoming };
      return next;
    });
  }, []);

  const refreshMemory = useCallback(
    async (silent = false) => {
      if (!desktop) return;
      if (!silent) setRefreshingMemory(true);
      try {
        const data = await api("memory_status");
        setMemory(data);
      } catch (error) {
        if (!silent) s.notify(String(error));
      } finally {
        if (!silent) setRefreshingMemory(false);
      }
    },
    [s],
  );

  useEffect(() => {
    if (!desktop) return;
    let active = true;
    let unlisten;

    void api("toolbox_download_defaults")
      .then((defaults) => {
        if (!active || !defaults) return;
        if (!s.settings.toolboxDownloadDir && defaults.directory) {
          setSaveDir(defaults.directory);
        }
        if (Array.isArray(defaults.tasks)) {
          setTasks(defaults.tasks.filter(shouldDisplayTask));
        }
      })
      .catch(() => {});

    void refreshMemory(true);
    const timer = window.setInterval(() => {
      void refreshMemory(true);
    }, 5000);

    void onToolboxDownload((event) => {
      if (active) upsertTask(event);
    }).then((stop) => {
      if (active) unlisten = stop;
      else stop?.();
    });

    return () => {
      active = false;
      window.clearInterval(timer);
      unlisten?.();
    };
  }, [refreshMemory, upsertTask, s.settings.toolboxDownloadDir]);

  async function handlePasteUrl() {
    setUrlError("");
    let pasted = "";
    try {
      if (desktop) {
        pasted = String((await api("toolbox_clipboard_text")) || "").trim();
      } else if (navigator.clipboard?.readText) {
        pasted = (await navigator.clipboard.readText()).trim();
      }
    } catch {
      s.notify("没读到剪贴板，请直接按 Ctrl+V 粘贴");
      return;
    }
    if (!pasted) {
      s.notify("剪贴板里现在是空的");
      return;
    }
    setUrl(pasted);
    const error = validateDownloadUrl(pasted);
    if (error) setUrlError(error);
  }

  async function handlePickDirectory() {
    await guarded(async () => {
      const chosen = await pickFile(undefined, true, saveDir || undefined);
      if (chosen) {
        setSaveDir(chosen);
        s.updateSettings({ toolboxDownloadDir: chosen });
      }
    });
  }

  async function handleOpenSaveDir() {
    if (!saveDir.trim()) return;
    await guarded(async () => {
      await api("toolbox_download_open_folder", { path: saveDir.trim() });
    });
  }

  async function startDownload(override) {
    const targetUrl = String(override?.url ?? url).trim();
    const error = validateDownloadUrl(targetUrl);
    if (error) {
      setUrlError(error);
      return;
    }
    setUrlError("");
    if (!desktop) {
      s.notify("这个功能要打开电脑版启动器才能用。");
      return;
    }
    setStarting(true);
    try {
      const task = await api("toolbox_download_start", {
        url: targetUrl,
        directory: override?.directory ?? saveDir,
        filename: override?.filename ?? customFilename.trim(),
        threads,
      });
      upsertTask(task);
      if (!override) {
        setUrl("");
        setCustomFilename("");
      }
    } catch (err) {
      const message = String(err);
      setUrlError(message);
      s.notify(message);
    } finally {
      setStarting(false);
    }
  }

  async function handleCancelTask(id) {
    await guarded(async () => {
      await api("toolbox_download_cancel", { id });
    });
  }

  async function handleRemoveTask(id) {
    setTasks((prev) => prev.filter((item) => item.id !== id));
    if (desktop) {
      await api("toolbox_download_remove", { id }).catch(() => {});
    }
  }

  async function handleOptimizeMemory() {
    if (!desktop) {
      s.notify("清理电脑内存要打开电脑版启动器才能用。");
      return;
    }
    setOptimizing(true);
    try {
      let result;
      try {
        result = await api("memory_optimize", { mode: "deep" });
      } catch (deepError) {
        if (String(deepError).includes("取消")) {
          result = await api("memory_optimize", { mode: "standard" });
        } else {
          throw deepError;
        }
      }
      if (result?.after) setMemory(result.after);
      const released = Math.max(
        result?.freedBytes || 0,
        result?.workingSetFreedBytes || 0,
      );
      const beforeLoad = result?.before?.loadPercent;
      const afterLoad = result?.after?.loadPercent;
      const loadSuffix =
        typeof beforeLoad === "number" &&
        typeof afterLoad === "number" &&
        beforeLoad !== afterLoad
          ? `（${beforeLoad}% → ${afterLoad}%）`
          : "";
      s.addCompletions([
        {
          id: `memory-${Date.now()}`,
          title: "内存优化完成",
          name:
            released >= 1024 * 1024
              ? `腾出 ${formatBytes(released)}${loadSuffix}`
              : `电脑内存已整理${loadSuffix}`,
          detail: "",
        },
      ]);
    } catch (error) {
      s.notify(String(error));
    } finally {
      setOptimizing(false);
    }
  }

  const loadPercent = memory?.loadPercent ?? 0;
  const memTone = memory ? memoryTone(loadPercent) : "";
  const autoThreshold = s.settings.autoMemoryThreshold ?? 85;

  return (
    <div className="toolbox-stack">
      {!desktop && (
        <div className="toolbox-preview-notice" role="status">
          <Info size={16} />
          <span>
            现在是网页预览，极速下载和电脑内存清理都要打开电脑版启动器才能用。
          </span>
        </div>
      )}

      <Card className="toolbox-card toolbox-downloader-card">
        <div className="toolbox-card-head">
          <div className="toolbox-card-title">
            <span className="settings-card-icon">
              <Download size={17} />
            </span>
            <div>
              <h3>极速下载</h3>
              <div className="toolbox-subtitle">
                把下载链接粘进来，用启动器自带的加速通道一起下，最高支持 64 条线同时下
              </div>
            </div>
          </div>
          <Badge tone="ok">上限 {threads} 路</Badge>
        </div>

        <form
          className="toolbox-url-bar"
          onSubmit={(event) => {
            event.preventDefault();
            void startDownload();
          }}
        >
          <Input
            aria-label="自定义下载链接"
            placeholder="把复制好的下载链接粘到这里"
            value={url}
            onChange={(event) => {
              setUrl(event.target.value);
              if (urlError) setUrlError("");
            }}
          />
          <Button type="button" onClick={() => void handlePasteUrl()}>
            <ClipboardPaste size={14} />
            粘贴链接
          </Button>
          <Button type="submit" primary busy={starting} disabled={!desktop}>
            <Download size={14} />
            开始下载
          </Button>
        </form>

        {urlError && (
          <p className="toolbox-error-text" role="alert">
            {urlError}
          </p>
        )}

        <div className="toolbox-options-grid">
          <div className="toolbox-field">
            <span className="toolbox-field-label">存到哪里</span>
            <div className="toolbox-field-control">
              <Input
                aria-label="下载保存目录"
                placeholder="默认存到电脑的「下载」文件夹"
                value={saveDir}
                onChange={(event) => setSaveDir(event.target.value)}
                onBlur={() => {
                  if (saveDir.trim()) {
                    s.updateSettings({ toolboxDownloadDir: saveDir.trim() });
                  }
                }}
              />
              <Button
                type="button"
                disabled={!desktop}
                onClick={() => void handlePickDirectory()}
              >
                <FolderOpen size={14} />
                选文件夹
              </Button>
              <Button
                type="button"
                disabled={!desktop || !saveDir.trim()}
                title="打开当前下载文件夹"
                onClick={() => void handleOpenSaveDir()}
              >
                <ExternalLink size={14} />
                打开目录
              </Button>
            </div>
          </div>

          <div className="toolbox-field">
            <span className="toolbox-field-label">改成什么文件名（可不填）</span>
            <div className="toolbox-field-control">
              <Input
                aria-label="自定义文件名"
                placeholder="不填就自动用原来的名字"
                value={customFilename}
                onChange={(event) => setCustomFilename(event.target.value)}
              />
            </div>
          </div>
        </div>

        <div className="toolbox-threads-row">
          <div className="toolbox-threads-info">
            <Gauge size={15} />
            <span>
              新任务和重试使用此并发上限。来源不支持分段时自动用单路下载。
            </span>
          </div>
          <div className="toolbox-threads-controls">
            {THREAD_PRESETS.map((preset) => (
              <button
                key={preset}
                type="button"
                className={`toolbox-thread-preset ${threads === preset ? "on" : ""}`}
                aria-pressed={threads === preset}
                onClick={() => setThreads(preset)}
              >
                {preset}
              </button>
            ))}
            <Input
              aria-label="自定义下载线程数"
              className="toolbox-thread-input"
              type="number"
              min={1}
              max={64}
              value={emptyThreads ? "" : threads}
              onBlur={() => setEmptyThreads(false)}
              onChange={(event) => {
                const raw = event.target.value;
                setEmptyThreads(raw === "");
                if (raw) setThreads(raw);
              }}
            />
          </div>
        </div>

        {tasks.length > 0 && (
          <div className="toolbox-task-list" aria-label="正在下载的任务">
            {tasks.map((task) => {
              const badge = taskStatusBadge(task);
              const probing = task.status === "probing";
              const active = probing || task.status === "downloading";
              const hasKnownSize = task.totalBytes > 0;
              const showBar = task.status === "downloading" && hasKnownSize;
              const percent = downloadProgressPercent(task);
              return (
                <div className="toolbox-task-item" key={task.id}>
                  <div className="toolbox-task-top">
                    <div className="toolbox-task-name">
                      <strong title={task.filename}>{task.filename}</strong>
                      <Badge tone={badge.tone}>{badge.label}</Badge>
                    </div>
                    <div className="toolbox-task-actions">
                      {active ? (
                        <Button
                          type="button"
                          onClick={() => void handleCancelTask(task.id)}
                        >
                          <X size={13} />
                          取消
                        </Button>
                      ) : (
                        <>
                          <Button
                            type="button"
                            onClick={() =>
                              void startDownload({
                                url: task.url,
                                directory: task.directory,
                              })
                            }
                          >
                            <RotateCcw size={13} />
                            重新下
                          </Button>
                          <Button
                            type="button"
                            aria-label={`移除 ${task.filename}`}
                            onClick={() => void handleRemoveTask(task.id)}
                          >
                            <Trash2 size={13} />
                            移除
                          </Button>
                        </>
                      )}
                    </div>
                  </div>

                  {showBar && (
                    <div className="toolbox-bar-track" aria-hidden="true">
                      <div
                        className="toolbox-bar-fill"
                        style={{ width: `${percent}%` }}
                      />
                    </div>
                  )}

                  {!probing && (
                    <div className="toolbox-task-meta">
                      <span>
                        {formatBytes(task.downloadedBytes)}
                        {hasKnownSize
                          ? ` / ${formatBytes(task.totalBytes)} (${percent}%)`
                          : ""}
                      </span>
                      <span>
                        {active
                          ? `${formatSpeed(task.speedBytesPerSec)} · ${formatEta(task.etaSeconds)}`
                          : "下载断了"}
                      </span>
                    </div>
                  )}

                  {task.error && (
                    <p className="toolbox-error-text">{task.error}</p>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </Card>

      <Card className="toolbox-card toolbox-memory-card">
        <div className="toolbox-card-head">
          <div className="toolbox-card-title">
            <span className="settings-card-icon">
              <Cpu size={17} />
            </span>
            <div>
              <h3>电脑内存清理</h3>
              <div className="toolbox-subtitle">
                帮整台电脑腾出闲置内存，浏览器、聊天软件和其他后台程序占着不用的内存都会一起放出来
              </div>
            </div>
          </div>
          <Badge tone={memTone}>
            {memory ? `电脑已用 ${loadPercent}%` : "正在读取"}
          </Badge>
        </div>

        <div className="toolbox-memory-meter">
          <div className="toolbox-memory-meter-head">
            <strong>{memory ? `${loadPercent}%` : "--"}</strong>
            <span>
              {memory
                ? `已用 ${formatBytes(memory.usedBytes)} / 总共 ${formatBytes(memory.totalBytes)}`
                : "打开电脑版启动器后会实时显示电脑内存占用"}
            </span>
          </div>
          <div className="toolbox-bar-track" aria-hidden="true">
            <div
              className={`toolbox-bar-fill ${memTone ? `tone-${memTone}` : ""}`}
              style={{ width: `${memory ? loadPercent : 0}%` }}
            />
          </div>
        </div>

        <div className="toolbox-metrics-grid">
          <div className="toolbox-metric">
            <span>现在还能用</span>
            <strong>
              {memory ? formatBytes(memory.availableBytes) : "--"}
            </strong>
          </div>
          <div className="toolbox-metric">
            <span>系统缓存占着</span>
            <strong>
              {memory ? formatBytes(memory.systemCacheBytes) : "--"}
            </strong>
          </div>
          <div className="toolbox-metric">
            <span>总共分配了</span>
            <strong>
              {memory ? formatBytes(memory.commitUsedBytes) : "--"}
            </strong>
          </div>
          <div className="toolbox-metric">
            <span>正在跑的程序</span>
            <strong>
              {memory && memory.processCount > 0
                ? `${memory.processCount} 个`
                : "--"}
            </strong>
          </div>
        </div>

        <div className="toolbox-actions-row">
          <Button
            type="button"
            primary
            busy={optimizing}
            disabled={!desktop || optimizing}
            onClick={() => void handleOptimizeMemory()}
          >
            <Zap size={14} />
            {optimizing ? "正在优化内存…" : "内存优化"}
          </Button>
          <Button
            type="button"
            busy={refreshingMemory}
            disabled={!desktop}
            onClick={() => void refreshMemory(false)}
          >
            <RefreshCw size={14} />
            刷新
          </Button>
        </div>

        <div className="toolbox-auto-row">
          <div className="toolbox-auto-label">
            <b>启动游戏前自动优化内存</b>
            <span>
              每次点启动游戏时，先帮电脑腾出闲置内存再开游戏，优化完会弹小灵动岛提醒
            </span>
          </div>
          <div className="toolbox-auto-controls">
            <Switch
              label="启动游戏前自动优化内存"
              on={s.settings.optimizeMemoryOnLaunch !== false}
              change={(optimizeMemoryOnLaunch) =>
                s.updateSettings({ optimizeMemoryOnLaunch })
              }
            />
          </div>
        </div>

        <div className="toolbox-auto-row">
          <div className="toolbox-auto-label">
            <b>内存快满时自动帮我清</b>
            <span>
              电脑内存用到这个比例时，后台悄悄清理一次，省得玩游戏卡顿（3 分钟内只清一次）
            </span>
          </div>
          <div className="toolbox-auto-controls">
            {AUTO_THRESHOLDS.map((value) => (
              <button
                key={value}
                type="button"
                className={`toolbox-thread-preset ${autoThreshold === value ? "on" : ""}`}
                aria-pressed={autoThreshold === value}
                disabled={!s.settings.autoMemoryOptimize}
                onClick={() => s.updateSettings({ autoMemoryThreshold: value })}
              >
                {value}%
              </button>
            ))}
            <Switch
              label="内存快满时自动帮我清"
              on={s.settings.autoMemoryOptimize === true}
              change={(autoMemoryOptimize) =>
                s.updateSettings({ autoMemoryOptimize })
              }
            />
          </div>
        </div>
      </Card>
    </div>
  );
}

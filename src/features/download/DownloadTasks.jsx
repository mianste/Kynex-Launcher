import {
  Download,
  CheckCircle2,
  CircleAlert,
  Loader2,
  RotateCcw,
  X,
} from "lucide-react";
import { Button, Modal, ProgressBar } from "../../components/ui";
import { useStore, guarded } from "../../store";
import { api } from "../../lib/bridge";
export function DownloadTasks({ onClose }) {
  const tasks = useStore((s) => s.tasks);
  const entries = Object.entries(tasks).reverse();
  const active = entries.filter(([, t]) => !t.finished && !t.error).length;
  return (
    <Modal
      wide
      title="下载任务"
      onClose={onClose}
      footer={
        <>
          <span>
            {active ? `${active} 个任务正在运行或排队` : "所有任务已结束"}
          </span>
          <Button
            onClick={() =>
              useStore.setState({
                tasks: Object.fromEntries(
                  entries.filter(([, t]) => !t.finished && !t.error),
                ),
              })
            }
          >
            清除已结束
          </Button>
        </>
      }
    >
      <div className="download-task-list">
        {!entries.length && (
          <div className="empty">
            <Download size={32} />
            <h3>还没有下载任务</h3>
            <p>安装游戏、资源或整合包后，在这里查看进度。</p>
          </div>
        )}
        {entries.map(([id, t]) => {
          const ended = t.finished || !!t.error;
          const cancelling = !ended && (t.cancelling || t.stage === "正在取消");
          const completion = t.finished && !t.error ? t.completion : undefined;
          const detail = completion
            ? completion.detail
            : t.error ||
              (ended ? (t.stage === "已取消" ? "任务已取消" : "已完成") : t.detail || `${t.done} / ${t.total}`);
          return (
            <article className="download-task-card" key={id}>
              <div className="download-task-heading">
                {t.error ? (
                  <CircleAlert size={22} className="download-task-icon error" />
                ) : ended ? (
                  <CheckCircle2 size={22} className="download-task-icon done" />
                ) : cancelling ? (
                  <Loader2 size={22} className="download-task-icon spin" />
                ) : (
                  <span className="download-task-icon active" aria-hidden="true">
                    <Download size={20} />
                  </span>
                )}
                <div>
                  <strong>{t.name || "下载任务"}</strong>
                  <small>{completion?.title ?? t.stage}</small>
                </div>
                {!ended && (
                  <Button
                    busy={cancelling}
                    disabled={cancelling}
                    onClick={() => {
                      useStore.setState((state) => ({
                        tasks: {
                          ...state.tasks,
                          [id]: {
                            ...state.tasks[id],
                            cancelling: true,
                            stage: "正在取消",
                            detail: "正在停止任务并清理临时文件",
                          },
                        },
                      }));
                      return guarded(() => api("cancel", { taskId: id }));
                    }}
                  >
                    <X size={14} />
                    {cancelling ? "正在取消" : "取消"}
                  </Button>
                )}
              </div>
              {!ended && <ProgressBar done={t.done} total={t.total} />}
              {detail && (
                <p className={t.error ? "download-task-error" : ""}>{detail}</p>
              )}
              {t.error && t.action && t.payload && (
                <Button
                  onClick={() =>
                    guarded(async () => {
                      const gameInstall = t.action === "install" || t.action === "import_pack" ||
                        (t.action === "install_project" && t.payload.kind === "modpacks");
                      const payload = gameInstall ? {
                        ...t.payload,
                        settings: { ...t.payload.settings, threads: useStore.getState().settings.threads },
                      } : t.payload;
                      await api(t.action, payload);
                      await useStore.getState().refresh();
                    })
                  }
                >
                  <RotateCcw size={14} />
                  重试
                </Button>
              )}
            </article>
          );
        })}
      </div>
    </Modal>
  );
}

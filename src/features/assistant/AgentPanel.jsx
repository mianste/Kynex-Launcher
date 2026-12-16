import { ChoiceInput } from "../../components/ui/LiquidInputs";
import { useEffect, useState } from "react";
import { listen } from "@tauri-apps/api/event";
import {
  BookOpen,
  History,
  MessageSquare,
  PackageCheck,
  Sparkles,
  Trash2,
  Wand2,
  Wrench,
} from "lucide-react";
import { Button, Card, Badge, ChoiceSelect, Modal } from "../../components/ui";
import { api, desktop, readableSize } from "../../lib/bridge";
import { useStore } from "../../store";
import { useAgent, running } from "./agentStore";
import "./agent.css";
import { AgentAdvanced, TemplateGallery, ShareImport } from "./AgentAdvanced";
import { AgentTools, TranslationProgress } from "./AgentTools";
import { useGuideSection } from "../../lib/guideNavigation";
export function openWorkshop() {
  window.dispatchEvent(new Event("kynex-close-assistant"));
  useStore.getState().setPage("workshop");
}
export async function startWorkshop(request, mode = "confirm") {
  const s = useStore.getState(),
    a = useAgent.getState();
  openWorkshop();
  a.fail("");
  if (a.starting) return;
  useAgent.setState({ starting: true });
  try {
    const r = await api("agent_start", {
      request,
      mode,
      autoConsent: mode === "auto",
      directoryId: s.directoryId,
    });
    if (r.rejected) {
      a.fail(r.reason || "此需求超出游戏范围。");
      return;
    }
    if (r.task) {
      a.receive({ taskId: r.task.id, type: "state", task: r.task });
      a.select(r.task.id);
    }
  } catch (e) {
    a.fail(String(e).replace(/^Error: /, ""));
  } finally {
    useAgent.setState({ starting: false });
  }
}
const operationNames = {
  snapshot_instance: "备份游戏文件",
  create_instance: "新建一套游戏",
  install_game: "安装游戏",
  install_loader: "安装加载器",
  install_mods_batch: "安装模组",
  install_resources: "安装资源包和光影",
  install_localization: "准备中文翻译",
  patch_config: "调整游戏设置",
  set_instance_settings: "设置内存和 Java",
  launch_verify: "试着启动游戏",
  finish: "完成搭建",
  repair_instance: "修复游戏",
  pack_update_apply: "更新整合包",
  pack_update_rollback: "恢复到更新前",
  migration_apply: "创建新版本游戏",
  performance_apply: "调整性能设置",
  localization_translate: "补上中文翻译",
  localization_community: "安装社区汉化",
  export_pack: "导出整合包",
};
const taskViews = [
  ["overview", "概览"],
  ["progress", "进度与备份"],
  ["localization", "汉化"],
  ["maintenance", "配置与排错"],
  ["versions", "更新与迁移"],
  ["export", "导出与分享"],
];
const statuses = {
  classifying: "检查需求",
  planning: "正在查询真实资源并规划",
  awaiting_approval: "等待确认",
  executing: "正在搭建",
  translating: "正在处理汉化",
  verifying: "正在启动验证",
  done: "已完成",
  failed: "已停止，请查看原因",
  cancelled: "已取消",
  updating: "正在更新",
  migrating: "正在迁移",
  repairing: "正在修复",
};
const quickPrompts = [
  {
    label: "1.20.1 轻量冒险",
    value: "做一个 1.20.1 Fabric 轻量冒险整合包，带小地图和优化模组，4GB 内存",
  },
  {
    label: "1.21.1 流畅养老",
    value: "做一个 1.21.1 Fabric 高帧率建筑养老整合包，带光影支持，4GB 内存",
  },
  {
    label: "科技探索",
    value: "做一个 1.20.1 Forge 机械动力与探索整合包，6GB 内存",
  },
];

function statusTone(status) {
  if (status === "done") return "ok";
  if (status === "failed" || status === "cancelled") return "bad";
  if (status === "awaiting_approval") return "warn";
  return undefined;
}

export function PlanCard({ plan, maintenance = false }) {
  const [details, setDetails] = useState(null);
  return (
    <Card className="agent-plan">
      <div className="agent-plan-head">
        <h3>{plan.name}</h3>
        <div className="agent-facts">
          <Badge>{plan.minecraft}</Badge>
          <Badge>
            {plan.loader.type} {plan.loader.version}
          </Badge>
          <Badge>{plan.memoryMb} MB</Badge>
          <Badge>{plan.mods.length} 个模组</Badge>
          <Badge>预计 {readableSize(plan.estimatedDownloadBytes)}</Badge>
        </div>
      </div>
      <p className="agent-plan-desc">
        {maintenance
          ? "这里先打开当前这套游戏的维护工具。每次改动前，还会请你确认。"
          : "确认后会另建一套游戏，下载需要的文件，并按方案设置。"}
      </p>
      {[...plan.notes, ...plan.warnings].length > 0 && (
        <div className="agent-plan-notes">
          {[...plan.notes, ...plan.warnings].map((s, i) => (
            <p className="agent-note" key={i}>
              {s}
            </p>
          ))}
        </div>
      )}
      <div className="agent-actions agent-plan-actions">
        {plan.mods.length > 0 && (
          <Button type="button" onClick={() => setDetails("mods")}>
            查看模组清单（{plan.mods.length}）
          </Button>
        )}
        <Button type="button" onClick={() => setDetails("settings")}>
          资源、汉化和配置详情
        </Button>
      </div>
      {details === "mods" && (
        <Modal
          title="模组清单"
          className="agent-workshop-modal"
          wide
          onClose={() => setDetails(null)}
        >
          {plan.mods.map((r) => (
            <article
              className="agent-resource"
              key={`${r.source}:${r.projectId}`}
            >
              <b>{r.name}</b>
              <small>
                {r.source === "modrinth" ? "Modrinth" : "CurseForge"} ·{" "}
                {r.side === "client"
                  ? "玩家端"
                  : r.side === "server"
                    ? "服务器端"
                    : "两边都能用"}{" "}
                · {r.required ? "必需" : "可选"}
              </small>
              <p>{r.reason}</p>
              <small>
                资源 ID{" "}
                <code>
                  {r.projectId} / {r.versionId}
                </code>
              </small>
            </article>
          ))}
        </Modal>
      )}
      {details === "settings" && (
        <Modal
          title="资源、汉化和配置详情"
          className="agent-workshop-modal"
          wide
          onClose={() => setDetails(null)}
        >
          <pre>
            {JSON.stringify(
              {
                resourcePacks: plan.resourcePacks,
                shaders: plan.shaders,
                localization: plan.localization,
                options: plan.options,
                configPatches: plan.configPatches,
              },
              null,
              2,
            )}
          </pre>
        </Modal>
      )}
    </Card>
  );
}
export function useWorkshopEvents() {
  useEffect(() => {
    if (!desktop) return;
    let alive = true;
    const subscription = listen("kynex-agent", ({ payload }) => {
      if (!alive) return;
      const store = useAgent.getState();
      const completed =
        payload.task?.status === "done" &&
        store.tasks.find((task) => task.id === payload.taskId)?.status !==
          "done";
      store.receive(payload);
      if (payload.type === "error" && payload.task?.error)
        useStore.getState().notify(payload.task.error);
      if (completed)
        void useStore
          .getState()
          .refresh()
          .catch(() => {});
    });
    void subscription
      .then(() => api("agent_list"))
      .then((tasks) => {
        if (!alive) return;
        const store = useAgent.getState();
        const receivedIds = new Set(store.tasks.map((task) => task.id));
        store.replace([
          ...store.tasks,
          ...tasks.filter((task) => !receivedIds.has(task.id)),
        ]);
      })
      .catch((error) => {
        if (alive)
          useAgent.getState().fail(String(error).replace(/^Error: /, ""));
      });
    return () => {
      alive = false;
      void subscription.then((fn) => fn()).catch(() => {});
    };
  }, []);
}
export function AgentPanel() {
  const a = useAgent();
  const s = useStore();
  const [request, R] = useState("");
  const [taskView, setTaskView] = useState({
    id: "",
    view: "overview",
  });
  const [busy, B] = useState(false);
  const [automatic, Automatic] = useState(false);
  const [snapshot, Snapshot] = useState("");
  const [confirm, C] = useState(null);
  const [deleteTask, setDeleteTask] = useState(null);
  const task = a.tasks.find((t) => t.id === a.selected);
  const active = !!task && running(task.status);
  const view = task && taskView.id === task.id ? taskView.view : "overview";
  useGuideSection("workshop", (section) => {
    if (!task) return;
    const next = taskViews.find(([key]) => key === section)?.[0];
    if (
      next &&
      (next === "overview" || next === "progress" || task.confirmedHash)
    ) {
      setTaskView({ id: task.id, view: next });
    }
  });
  useEffect(() => {
    if (!a.error) return;
    const timer = setTimeout(() => useAgent.getState().fail(""), 5000);
    return () => clearTimeout(timer);
  }, [a.error]);
  useEffect(() => {
    Snapshot("");
  }, [task?.id]);
  async function deleteRecord() {
    if (!deleteTask || busy) return;
    B(true);
    a.fail("");
    try {
      await api("agent_delete", { taskId: deleteTask.id });
      a.remove(deleteTask.id);
      setDeleteTask(null);
      s.notify("已删除任务记录");
    } catch (e) {
      a.fail(String(e).replace(/^Error: /, ""));
      setDeleteTask(null);
    } finally {
      B(false);
    }
  }
  async function action(command, payload = {}) {
    if (!task || busy) return;
    B(true);
    a.fail("");
    try {
      await api(command, {
        taskId: task.id,
        planHash: task.planHash,
        accountId: s.accountId,
        settings: s.settings,
        ...payload,
      });
      const next = await api("agent_get", { taskId: task.id });
      a.receive({ taskId: next.id, type: "state", task: next });
    } catch (e) {
      a.fail(String(e).replace(/^Error: /, ""));
    } finally {
      B(false);
      C(null);
    }
  }
  const currentInstance = s.instances?.find((item) => item.id === s.selected);
  function attachCurrentInstance() {
    if (active || busy || !s.selected) return;
    B(true);
    void api("agent_attach", {
      directoryId: s.directoryId,
      id: s.selected,
    })
      .then((v) => {
        a.receive({
          taskId: v.task.id,
          type: "plan",
          task: v.task,
        });
        a.select(v.task.id);
      })
      .catch((e) => a.fail(String(e)))
      .finally(() => B(false));
  }
  return (
    <section className="agent-panel" aria-labelledby="workshop-title">
      <header className="agent-header">
        <div className="agent-header-title">
          <h1 id="workshop-title">AI 整合包工坊（测试）</h1>
          {currentInstance && (
            <Badge>
              当前实例：{currentInstance.name || currentInstance.id}
            </Badge>
          )}
        </div>
        <div className="agent-actions">
          <Button
            type="button"
            onClick={() =>
              window.dispatchEvent(
                new CustomEvent("kynex-open-guide", {
                  detail: { page: "workshop", scope: "workshop" },
                }),
              )
            }
          >
            <BookOpen size={14} />
            使用引导
          </Button>
          <Button
            type="button"
            onClick={() =>
              window.dispatchEvent(new Event("kynex-open-assistant"))
            }
          >
            <MessageSquare size={14} />
            返回对话
          </Button>
        </div>
      </header>
      <div className="agent-workspace">
        <aside className="agent-sidebar">
          <Card className="agent-controls">
            <div className="agent-card-head">
              <div className="agent-card-title">
                <Wand2 size={15} />
                <h2>新建或维护整合包</h2>
              </div>
            </div>
            <div className="agent-quick-entries">
              <TemplateGallery onSelect={R} />
              <ShareImport />
              <Button
                type="button"
                disabled={active || busy || !s.selected}
                onClick={attachCurrentInstance}
              >
                <Wrench size={14} />
                维护当前实例
              </Button>
            </div>
            <label className="agent-request">
              <span>想制作什么整合包？</span>
              <textarea
                value={request}
                onChange={(e) => R(e.target.value)}
                placeholder="例如：做一个 1.20.1 Fabric 轻量冒险包，4GB 内存"
                disabled={active || busy}
              />
            </label>
            <div className="agent-prompt-chips" aria-label="快捷示例">
              {quickPrompts.map((item) => (
                <button
                  key={item.label}
                  type="button"
                  disabled={active || busy}
                  onClick={() => R(item.value)}
                >
                  {item.label}
                </button>
              ))}
            </div>
            <label className="agent-automatic">
              <ChoiceInput
                type="checkbox"
                checked={automatic}
                onChange={(e) => Automatic(e.target.checked)}
                disabled={active || busy}
              />
              <span>确认后自动搭建。启动失败时最多尝试修复三次。</span>
            </label>
            <div className="agent-composer-submit">
              <Button
                type="button"
                primary
                busy={a.starting}
                disabled={active || busy || !request.trim()}
                onClick={() =>
                  void startWorkshop(request, automatic ? "auto" : "confirm")
                }
              >
                <Sparkles size={15} />
                生成计划
              </Button>
            </div>
          </Card>
          {a.error && (
            <div className="notice error" role="alert">
              {a.error}
            </div>
          )}
          <Card className="agent-history">
            <div className="agent-card-head">
              <div className="agent-card-title">
                <History size={15} />
                <h2>任务记录（{a.tasks.length}）</h2>
              </div>
            </div>
            {a.tasks.length === 0 ? (
              <div className="agent-history-empty">
                <p>暂无任务</p>
                <span>生成的整合包方案和维护记录会保留在这里</span>
              </div>
            ) : (
              <ul className="agent-task-list">
                {a.tasks.map((record) => {
                  const name = record.plan?.name || record.request.slice(0, 24);
                  return (
                    <li key={record.id}>
                      <button
                        type="button"
                        onClick={() => a.select(record.id)}
                        aria-pressed={a.selected === record.id}
                      >
                        <strong>{name}</strong>
                        <small>{statuses[record.status] || record.status}</small>
                      </button>
                      {!running(record.status) && (
                        <Button
                          type="button"
                          title="删除任务记录"
                          aria-label={"删除任务记录：" + name}
                          disabled={busy}
                          onClick={() => setDeleteTask(record)}
                        >
                          <Trash2 size={15} />
                        </Button>
                      )}
                    </li>
                  );
                })}
              </ul>
            )}
          </Card>
        </aside>
        <Card className="agent-detail" key={task?.id || "empty"}>
          {task ? (
            <>
              <div className="agent-detail-header">
                <div className="agent-detail-heading">
                  <h2 className="agent-selected-title">
                    {task.plan?.name || task.request.slice(0, 28)}
                  </h2>
                  <div className="agent-status" role="status">
                    <Badge tone={statusTone(task.status)}>
                      {statuses[task.status] || task.status}
                    </Badge>
                    <span className="agent-budget-chip">
                      已下载 {readableSize(task.budget.downloadedBytes || 0)} / 2 GB
                    </span>
                  </div>
                </div>
                {active && task.status !== "translating" && (
                  <Button
                    type="button"
                    onClick={() =>
                      void api("agent_cancel", { taskId: task.id }).catch((e) =>
                        a.fail(String(e)),
                      )
                    }
                  >
                    停止任务
                  </Button>
                )}
              </div>
              {task.status === "translating" && view !== "localization" && (
                <TranslationProgress task={task} />
              )}
              {active && task.status !== "translating" && (
                <div className="agent-progress-banner">
                  <progress
                    max={Math.max(1, task.steps.length)}
                    value={task.steps.filter((v) => v.status === "done").length}
                    aria-label="工坊步骤进度"
                  />
                  {a.progress[task.id]?.stage && (
                    <p>{a.progress[task.id]?.stage}</p>
                  )}
                </div>
              )}
              <nav className="agent-tabs" aria-label="任务详情">
                {taskViews
                  .filter(
                    ([key]) =>
                      key === "overview" ||
                      key === "progress" ||
                      task.confirmedHash,
                  )
                  .map(([key, label]) => (
                    <button
                      key={key}
                      type="button"
                      aria-pressed={view === key}
                      data-workshop-view={key}
                      onClick={() => setTaskView({ id: task.id, view: key })}
                    >
                      {label}
                    </button>
                  ))}
              </nav>
              <div hidden={view !== "overview"} className="agent-tab-content">
                {task.plan && (
                  <PlanCard plan={task.plan} maintenance={task.maintenance} />
                )}
                {task.status === "awaiting_approval" && (
                  <div className="agent-actions">
                    <Button
                      type="button"
                      onClick={() => {
                        s.notify("计划已保存在本地任务记录中。");
                      }}
                    >
                      仅保存计划
                    </Button>
                    <Button type="button" primary onClick={() => C("build")}>
                      {task.maintenance ? "启用维护工具" : "开始搭建"}
                    </Button>
                    <Button
                      type="button"
                      onClick={() => void action("agent_cancel")}
                    >
                      取消
                    </Button>
                  </div>
                )}
                {["failed", "cancelled"].includes(task.status) &&
                  !task.maintenance &&
                  !!task.confirmedHash && (
                    <div className="agent-actions">
                      <Button
                        type="button"
                        disabled={busy}
                        onClick={() => void action("agent_resume")}
                      >
                        从已完成步骤继续
                      </Button>
                      {task.rollbackSnapshot && (
                        <Button
                          type="button"
                          disabled={busy}
                          onClick={() => C("rollback")}
                        >
                          回滚到执行前
                        </Button>
                      )}
                    </div>
                  )}
                {task.status === "done" && (
                  <div className="agent-actions">
                    <Button
                      type="button"
                      onClick={() => {
                        useStore.setState({ selected: task.instanceId });
                        s.setPage("library");
                      }}
                    >
                      在实例库查看
                    </Button>
                    <Button
                      type="button"
                      disabled={busy}
                      onClick={() => C("rollback")}
                    >
                      回滚
                    </Button>
                  </div>
                )}
              </div>
              <div hidden={view !== "progress"} className="agent-tab-content">
                {task.error && (
                  <section className="agent-log-section">
                    <h3>最近一次结果</h3>
                    <p>{task.error}</p>
                  </section>
                )}
                {!!task.steps.length && (
                  <ol className="agent-timeline">
                    {task.steps.map((step, i) => (
                      <li key={i} data-status={step.status}>
                        <div>
                          <b>{step.name}</b>
                          <span>
                            {step.status === "done"
                              ? "完成"
                              : step.status === "running"
                                ? "进行中"
                                : step.status === "failed"
                                  ? "失败"
                                  : "等待"}
                            {step.elapsedMs > 0
                              ? ` · ${(step.elapsedMs / 1000).toFixed(1)}s`
                              : ""}
                          </span>
                        </div>
                        {step.detail && <p>{step.detail}</p>}
                      </li>
                    ))}
                  </ol>
                )}
                {task.snapshots.length > 0 && (
                  <section className="agent-log-section">
                    <h3>从备份恢复</h3>
                    <ChoiceSelect
                      aria-label="选择备份"
                      value={snapshot}
                      onValueChange={Snapshot}
                      options={[
                        { value: "", label: "开始前的备份" },
                        ...task.snapshots.map((id, index) => ({
                          value: id,
                          label: `第 ${index + 1} 份备份`,
                          hint: task.steps.find(
                            (step) => step.snapshotId === id,
                          )?.name,
                        })),
                      ]}
                    />
                    <Button
                      type="button"
                      disabled={active || busy}
                      onClick={() => C("rollback")}
                    >
                      恢复这份备份
                    </Button>
                  </section>
                )}
                {!!task.audit.length && (
                  <section className="agent-log-section">
                    <h3>操作记录</h3>
                    {task.audit.map((v, i) => (
                      <p key={i}>
                        {operationNames[v.tool] ?? "工坊操作"} · {v.result} ·{" "}
                        {(v.elapsedMs / 1000).toFixed(1)}s
                      </p>
                    ))}
                  </section>
                )}
                {!task.error &&
                  task.steps.length === 0 &&
                  task.snapshots.length === 0 &&
                  task.audit.length === 0 && (
                    <p className="muted">任务开始后会显示进度和操作记录。</p>
                  )}
              </div>
              {task.confirmedHash && (
                <>
                  <div hidden={view !== "localization"}>
                    <AgentTools task={task} group="localization" />
                  </div>
                  <div
                    hidden={view !== "maintenance"}
                    className="agent-tab-content"
                  >
                    <AgentTools task={task} group="maintenance" />
                    <AgentAdvanced task={task} group="performance" />
                  </div>
                  <div hidden={view !== "versions"}>
                    <AgentAdvanced task={task} group="versions" />
                  </div>
                  <div hidden={view !== "export"} className="agent-tab-content">
                    <AgentTools task={task} group="export" />
                    <AgentAdvanced task={task} group="share" />
                  </div>
                </>
              )}
            </>
          ) : (
            <div className="agent-empty-state">
              <div className="agent-empty-emblem" aria-hidden="true">
                <PackageCheck size={28} />
              </div>
              <p className="agent-empty">
                生成计划或选择任务后，在这里查看详情。
              </p>
              <div className="agent-guide-cards">
                <article className="agent-guide-card">
                  <span>01</span>
                  <b>说说你想玩啥</b>
                  <p>写上版本和想玩的风格，或者直接挑个现成模板，AI 帮你找齐能用的模组。</p>
                </article>
                <article className="agent-guide-card">
                  <span>02</span>
                  <b>点确认自动装好</b>
                  <p>帮你单独建好游戏、把模组和文件全下齐、顺手调好设置，改之前还会先留备份。</p>
                </article>
                <article className="agent-guide-card">
                  <span>03</span>
                  <b>汉化修错都能管</b>
                  <p>模组没中文可以一键补翻译，进不去游戏能帮你查是哪个模组炸了，还能打包发给朋友。</p>
                </article>
              </div>
            </div>
          )}
        </Card>
      </div>
      {deleteTask && (
        <Modal
          title="删除任务记录"
          onClose={() => {
            if (!busy) setDeleteTask(null);
          }}
        >
          <p>
            删除「{deleteTask.plan?.name || deleteTask.request.slice(0, 24)}
            」的任务记录？对应的游戏、存档和模组会保留。
          </p>
          <div className="agent-actions">
            <Button
              type="button"
              disabled={busy}
              onClick={() => setDeleteTask(null)}
            >
              取消
            </Button>
            <Button
              type="button"
              primary
              busy={busy}
              onClick={() => void deleteRecord()}
            >
              删除记录
            </Button>
          </div>
        </Modal>
      )}
      {confirm && task && (
        <Modal
          title={
            confirm === "build"
              ? task.maintenance
                ? "确认启用维护工具"
                : "确认搭建整合包"
              : "确认回滚"
          }
          onClose={() => C(null)}
        >
          <p>
            {confirm === "build"
              ? task.maintenance
                ? "只关联当前实例并启用维护工具，此步不会安装资源或修改配置。每次实际写操作仍需单独确认。"
                : "将创建独立实例并下载游戏、加载器、模组和它们需要的文件，写入计划列出的配置，最后短暂启动游戏验证。每步操作前都会备份。请先关闭其他游戏。"
              : "将恢复本任务执行前的配置和资源，存档不会被修改；恢复前会再次备份当前状态。"}
          </p>
          {confirm === "build" && !s.accountId && (
            <p>请先在启动器选择账号；没有账号时可以安装，但启动验证会暂停。</p>
          )}
          <Button
            primary
            type="button"
            busy={busy}
            onClick={() =>
              void action(
                confirm === "build" ? "agent_confirm" : "agent_tool",
                confirm === "rollback"
                  ? {
                      tool: "restore_snapshot",
                      confirmed: true,
                      args: { snapshotId: snapshot || task.rollbackSnapshot },
                    }
                  : {},
              )
            }
          >
            确认{confirm === "build" ? "并开始" : "回滚"}
          </Button>
        </Modal>
      )}
    </section>
  );
}

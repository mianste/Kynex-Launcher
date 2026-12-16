import { create } from "zustand";
import { FormattedAnswer } from "../assistant/FormattedAnswer";
import { Button, Modal } from "../../components/ui";
import { useStore, guarded } from "../../store";
export function diagnosisAssistantMessage(event) {
  if (!event) return null;
  const reason = typeof event.reason === "string" ? event.reason.trim() : "";
  if (event.status === "done" && event.report) {
    const heading = event.autoDiagnosis
      ? reason
        ? `## 游戏异常退出 · AI 分析（${reason}）`
        : "## 游戏异常退出 · AI 分析"
      : "## 日志分析";
    return {
      role: "assistant",
      content: `${heading}\n\n${event.report}`,
      createdAt: Date.now(),
    };
  }
  if (event.autoDiagnosis && event.status === "error") {
    const detail = event.error || "日志分析未完成，请重试";
    const heading = reason
      ? `## 游戏异常退出 · 分析未完成（${reason}）`
      : "## 游戏异常退出 · 分析未完成";
    return {
      role: "assistant",
      content: `${heading}\n\n${detail}`,
      createdAt: Date.now(),
      status: "error",
      error: detail,
    };
  }
  return null;
}

export const useDiagnosis = create((set) => ({
  event: null,
  automaticResult: null,
  dismissAutomatic: () => set({ automaticResult: null }),
  open: false,
  unread: false,
  markRead: () => set({ unread: false }),
  receive: (event) =>
    set((s) => {
      const nextEvent = {
        ...s.event,
        ...event,
        autoDiagnosis: event.autoDiagnosis === true,
        error: event.error,
        report: event.status === "analyzing" ? undefined : event.report,
      };
      return {
        event: nextEvent,
        open: event.autoDiagnosis !== true,
        ...(event.autoDiagnosis === true &&
        ["done", "error"].includes(event.status)
          ? { automaticResult: nextEvent }
          : {}),
        unread: true,
      };
    }),
  close: () => set({ open: false }),
}));
export function DiagnosisPopup() {
  const event = useDiagnosis((state) => state.automaticResult);
  const close = useDiagnosis((state) => state.dismissAutomatic);
  if (!event) return null;
  return (
    <Modal
      title={
        event.error ? "游戏异常退出 · 分析未完成" : "游戏异常退出 · AI 分析结果"
      }
      onClose={close}
      footer={
        <>
          <Button
            onClick={() => {
              close();
              window.dispatchEvent(new Event("kynex-open-assistant"));
            }}
          >
            去 AI 助手查看
          </Button>
          <Button primary onClick={close}>
            知道了
          </Button>
        </>
      }
    >
      <DiagnosisResult event={event} />
    </Modal>
  );
}

export function DiagnosisResult({ event }) {
  return (
    <div aria-live="polite">
      <p>{event.reason}</p>
      {event.status === "analyzing" ? (
        <p role="status">正在帮你看这次的崩溃日志，稍等一下…</p>
      ) : event.error ? (
        <div className="notice error">{event.error}</div>
      ) : (
        <>
          <div
            style={{
              whiteSpace: "pre-wrap",
              overflowWrap: "anywhere",
              maxHeight: 360,
              overflowY: "auto",
            }}
          >
            <FormattedAnswer text={event.report || ""} />
          </div>
          <Button
            onClick={() =>
              void guarded(async () => {
                await navigator.clipboard.writeText(event.report || "");
                useStore.getState().notify("诊断结果已复制");
              })
            }
          >
            复制诊断结果
          </Button>
        </>
      )}
    </div>
  );
}
export { ModelSettings as DeepSeekSettings } from "../assistant/ModelSettings";

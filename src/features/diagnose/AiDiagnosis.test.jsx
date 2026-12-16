import { beforeEach, describe, expect, it, vi } from "vitest";
vi.mock("../../store", () => ({ useStore: vi.fn(), guarded: vi.fn() }));
import { useDiagnosis, diagnosisAssistantMessage } from "./AiDiagnosis";

describe("自动分析结果弹窗", () => {
  beforeEach(() =>
    useDiagnosis.setState({
      event: null,
      automaticResult: null,
      open: false,
      unread: false,
    }),
  );
  it("分析中不打开聊天，完成后展示完整结果并保留退出原因", () => {
    useDiagnosis
      .getState()
      .receive({
        autoDiagnosis: true,
        status: "analyzing",
        reason: "测试实例退出",
      });
    expect(useDiagnosis.getState().open).toBe(false);
    expect(useDiagnosis.getState().automaticResult).toBe(null);
    useDiagnosis
      .getState()
      .receive({
        autoDiagnosis: true,
        status: "done",
        report: "原因与处理建议",
      });
    expect(useDiagnosis.getState().automaticResult).toMatchObject({
      reason: "测试实例退出",
      report: "原因与处理建议",
    });
    useDiagnosis.getState().dismissAutomatic();
    expect(useDiagnosis.getState().automaticResult).toBe(null);
  });
  it("失败也可弹窗，手动分析继续走原来的聊天入口", () => {
    useDiagnosis
      .getState()
      .receive({ autoDiagnosis: true, status: "error", error: "连接失败" });
    expect(useDiagnosis.getState().automaticResult.error).toBe("连接失败");
    useDiagnosis
      .getState()
      .receive({ status: "analyzing", reason: "手动日志" });
    expect(useDiagnosis.getState().open).toBe(true);
    expect(useDiagnosis.getState().event.autoDiagnosis).toBe(false);
  });
  it("自动报错弹窗的完成与失败结果都会生成可写入 AI 助手对话的记录", () => {
    expect(
      diagnosisAssistantMessage({
        autoDiagnosis: true,
        status: "analyzing",
        reason: "游戏退出（代码 1）",
      }),
    ).toBe(null);
    const done = diagnosisAssistantMessage({
      autoDiagnosis: true,
      status: "done",
      reason: "游戏退出（代码 1）",
      report: "缺少 Fabric API",
    });
    expect(done).toMatchObject({
      role: "assistant",
      content: "## 游戏异常退出 · AI 分析（游戏退出（代码 1））\n\n缺少 Fabric API",
    });
    const failed = diagnosisAssistantMessage({
      autoDiagnosis: true,
      status: "error",
      reason: "游戏退出（代码 1）",
      error: "模型连接超时",
    });
    expect(failed).toMatchObject({
      role: "assistant",
      status: "error",
      error: "模型连接超时",
      content: "## 游戏异常退出 · 分析未完成（游戏退出（代码 1））\n\n模型连接超时",
    });
    const manual = diagnosisAssistantMessage({
      autoDiagnosis: false,
      status: "done",
      report: "手动分析报告",
    });
    expect(manual).toMatchObject({
      role: "assistant",
      content: "## 日志分析\n\n手动分析报告",
    });
  });
});

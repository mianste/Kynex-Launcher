import { create } from "zustand";
import { useEffect, useState } from "react";
import { api, desktop } from "../../lib/bridge";
import { Button, Modal, Row, Badge } from "../../components/ui";
import { useStore } from "../../store";
import { GUIDE_KEY } from "../assistant/Onboarding";
const useHotfix = create((set) => ({
  status: null,
  set: (s) => set({ status: s }),
}));
export function HotfixStartup({ ready }) {
  useEffect(() => {
    if (!ready || !desktop) return;
    void api("hotfix_ready").catch(() => {});
    const check = () => {
      if (localStorage.getItem(GUIDE_KEY) !== "done") return;
      void api("hotfix_check")
        .then(async (reply) => {
          useHotfix.getState().set(await api("hotfix_status"));
          if (reply.status === "available")
            useStore
              .getState()
              .notify("有可用的小修复补丁，请到设置 → 更新查看。");
        })
        .catch(() => {});
    };
    let initialTimer = 0;
    if (useStore.getState().settings.checkUpdatesOnStartup !== false) {
      initialTimer = window.setTimeout(check, 2600);
    }
    window.addEventListener("kynex-guide-finished", check);
    return () => {
      window.clearTimeout(initialTimer);
      window.removeEventListener("kynex-guide-finished", check);
    };
  }, [ready]);
  return null;
}
export function HotfixSettings() {
  const { status, set } = useHotfix();
  const s = useStore();
  const [busy, B] = useState(false);
  const [message, M] = useState("");
  const [confirm, C] = useState(null);
  useEffect(() => {
    if (desktop)
      void api("hotfix_status")
        .then(set)
        .catch((e) => M(String(e)));
  }, []);
  async function check() {
    B(true);
    M("");
    try {
      const reply = await api("hotfix_check");
      set(await api("hotfix_status"));
      M(
        reply.status === "available"
          ? "发现小修复补丁，可查看说明后应用。"
          : reply.status === "unpublished"
            ? "当前版本尚未发布热修复补丁。"
            : "当前没有需要应用的小修复。",
      );
    } catch (e) {
      M(String(e));
    } finally {
      B(false);
    }
  }
  async function apply() {
    if (!confirm) return;
    B(true);
    M("");
    try {
      await api(confirm === "apply" ? "hotfix_install" : "hotfix_rollback");
      location.reload();
    } catch (e) {
      M(String(e));
      C(null);
      B(false);
    }
  }
  const working =
    s.busy ||
    !!(
      s.task &&
      !s.task.finished &&
      s.task.done < s.task.total &&
      !s.task.error
    );
  return (
    <section className="hotfix-settings">
      <h3>界面小修复</h3>
      <p>
        只修界面和小问题时可以直接打补丁，不用重装整个启动器。装完会自动刷新一下界面。
      </p>
      <Row title="当前界面补丁">
        <Badge>
          {status?.revision ? `小修复 ${status.revision}` : "原版界面"}
        </Badge>
        <Button disabled={!desktop || busy} onClick={() => void check()}>
          检查小修复
        </Button>
        {status?.canRollback && (
          <Button disabled={busy || working} onClick={() => C("rollback")}>
            撤回这次修复
          </Button>
        )}
      </Row>
      {status?.available && (
        <div className="notice">
          <b>有新的小修复 {status.available.revision}</b>
          <p>{status.available.notes}</p>
          <Button primary disabled={busy || working} onClick={() => C("apply")}>
            应用修复
          </Button>
        </div>
      )}
      {working && <p>请先等手头的下载或安装结束，再应用或撤回小修复。</p>}
      {message && <p role="status">{message}</p>}
      {confirm && (
        <Modal
          title={confirm === "apply" ? "应用小修复" : "撤回这次修复"}
          onClose={() => {
            if (!busy) C(null);
          }}
          footer={
            <>
              <Button disabled={busy} onClick={() => C(null)}>
                取消
              </Button>
              <Button primary disabled={busy} onClick={() => void apply()}>
                {busy ? "正在检查…" : "确认并刷新界面"}
              </Button>
            </>
          }
        >
          <p>
            {confirm === "apply"
              ? status?.available?.notes
              : "退回上一个界面补丁，没有的话就恢复原版界面。"}
          </p>
          <p>
            游戏、账号和设置都会留着，只是没发出去的聊天草稿会清空。如果补丁有问题，会自动退回原来的界面。
          </p>
        </Modal>
      )}
    </section>
  );
}

import { useCallback, useEffect, useRef, useState } from "react";
import { api, desktop } from "../../lib/bridge";
import { Button } from "../../components/ui";
import { useStore } from "../../store";
export function unreadInsights(items) {
  return items.some((item) => !item.seen);
}
export function useInsights(ready, open, directoryId) {
  const [items, Items] = useState([]),
    [error, E] = useState("");
  const isOpen = useRef(open);
  isOpen.current = open;
  const load = useCallback(
    async (check = false) => {
      try {
        let rows = await api("agent_tool", {
          tool: check ? "insights_check" : "insights_list",
          directoryId,
          requestId: crypto.randomUUID(),
          args: { markRead: isOpen.current },
        });
        if (isOpen.current && Array.isArray(rows) && unreadInsights(rows)) {
          rows = await api("agent_tool", {
            tool: "insights_list",
            directoryId,
            args: { markRead: true },
          });
        }
        if (Array.isArray(rows)) Items(rows);
        E("");
      } catch {
        E("提醒检查暂未完成，可稍后重试。");
      }
    },
    [directoryId],
  );
  useEffect(() => {
    if (!ready || !desktop) return;
    const check = () => void load(true);
    const startup = setTimeout(check, 15000),
      timer = setInterval(check, 6 * 3600000);
    return () => {
      clearTimeout(startup);
      clearInterval(timer);
    };
  }, [ready, load]);
  useEffect(() => {
    if (ready && desktop) void load();
  }, [load, ready]);
  const unread = unreadInsights(items);
  useEffect(() => {
    if (ready && desktop && open && unread) void load();
  }, [open, unread, load, ready]);
  async function dismiss(key, forever) {
    try {
      await api("agent_tool", {
        tool: "insights_dismiss",
        directoryId,
        confirmed: true,
        args: { key, forever },
      });
      await load();
    } catch {
      E("忽略提醒失败，请重试。");
    }
  }
  return {
    items,
    error,
    unread,
    dismiss,
    refresh: () => load(true),
  };
}
export function InsightPanel({ items, error, dismiss, refresh }) {
  const setPage = useStore((state) => state.setPage);
  return (
    <details className="agent-insights">
      <summary>实例提醒（{items.length}）</summary>
      <p>只提示，不会自动修改实例。结果仅保存在本机。</p>
      <Button type="button" onClick={() => void refresh()}>
        检查提醒
      </Button>
      {error && <p role="status">{error}</p>}
      {items.map((item) => (
        <article key={item.key}>
          <b>{item.title}</b>
          <p>{item.message}</p>
          <div className="agent-actions">
            {item.instanceId && (
              <Button
                type="button"
                onClick={() => {
                  useStore.setState({ selected: item.instanceId });
                  setPage("library");
                }}
              >
                查看实例
              </Button>
            )}
            <Button type="button" onClick={() => void dismiss(item.key, false)}>
              忽略 7 天
            </Button>
            <Button type="button" onClick={() => void dismiss(item.key, true)}>
              永久忽略
            </Button>
          </div>
        </article>
      ))}
    </details>
  );
}

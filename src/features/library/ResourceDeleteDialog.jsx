import { useCallback, useState } from "react";
import { Button, Modal } from "../../components/ui";
import { api, desktop } from "../../lib/bridge";
export function ResourceDeleteDialog({ request, close, completed }) {
  const [busy, Busy] = useState(false);
  const [names, Names] = useState(request.names);
  const [error, ErrorText] = useState("");
  const dismiss = useCallback(() => {
    if (!busy) close();
  }, [busy, close]);
  async function remove() {
    Busy(true);
    ErrorText("");
    try {
      const result = await api("delete_resources", {
        directoryId: request.directoryId,
        id: request.id,
        kind: request.kind,
        world: request.world,
        directory: request.directory,
        names,
      });
      Names(result.failed.map((r) => r.name));
      if (result.deleted.length) await completed(result.deleted);
      if (result.failed.length || result.warnings.length) {
        ErrorText(
          [
            ...result.failed.map((r) => `${r.name}：${r.error}`),
            ...result.warnings,
          ].join("\n"),
        );
      } else close();
    } catch (error) {
      ErrorText(String(error));
    } finally {
      Busy(false);
    }
  }
  return (
    <Modal
      title={`永久删除${request.label}`}
      onClose={dismiss}
      className="resource-delete-dialog"
      footer={
        <>
          <Button disabled={busy} onClick={dismiss}>
            {names.length ? "取消" : "关闭"}
          </Button>
          {!!names.length && (
            <Button
              primary
              className="resource-delete-confirm"
              busy={busy}
              disabled={!desktop}
              onClick={() => void remove()}
            >
              永久删除（{names.length}）
            </Button>
          )}
        </>
      }
    >
      <p>所选{request.label}将从磁盘永久删除，无法恢复。</p>
      {request.world && <p className="muted">存档：{request.world}</p>}
      {request.shared && (
        <p className="notice">
          当前使用共享目录，删除后会影响使用此目录的其他实例。
        </p>
      )}
      <ul className="resource-delete-files">
        {names.map((name) => (
          <li key={name}>{name}</li>
        ))}
      </ul>
      {!!error && (
        <p
          className="notice error"
          role="alert"
          style={{ whiteSpace: "pre-wrap" }}
        >
          {error}
        </p>
      )}
    </Modal>
  );
}

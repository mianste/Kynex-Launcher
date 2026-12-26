import { useEffect } from "react";
import { Check, CircleAlert, Info, RefreshCw } from "lucide-react";
import { useStore } from "../../store";
import { MotionPresence } from "./Motion";
import { ControlGlass } from "./LiquidGlass";
import { SURFACE_CARD } from "../liquid-glass/glass-popup";
import "./toast.css";

function messageTone(message) {
  if (/失败|错误|异常|无法|超时|出错|error|failed/i.test(message))
    return "error";
  if (/已|成功|完成/.test(message)) return "success";
  return "info";
}

const icons = {
  success: Check,
  error: CircleAlert,
  info: Info,
  checking: RefreshCw,
};

export function Toast() {
  const message = useStore((s) => s.message);
  const messageId = useStore((s) => s.messageId);
  const completion = useStore((s) => s.completions[0]);
  const checking = useStore((s) => s.checkingUpdate);
  const dismissCompletion = useStore((s) => s.dismissCompletion);
  // An interrupted completion stays in the queue and gets its full time later.
  const item = message ? null : completion;
  const tone = message ? messageTone(message) : item ? "success" : "checking";
  const Icon = icons[tone];
  const text = message || item?.title || (checking && "正在检查更新");
  const id = message ? `message-${messageId}` : (item?.id ?? "checking");
  useEffect(() => {
    if (!message && !item) return;
    const timer = setTimeout(
      () => {
        if (item) dismissCompletion(item.id);
        else if (useStore.getState().messageId === messageId)
          useStore.setState({ message: "" });
      },
      message ? 5000 : 2500,
    );
    return () => clearTimeout(timer);
  }, [message, messageId, item, dismissCompletion]);

  return (
    <MotionPresence toast>
      {text ? (
        <div
          role="status"
          aria-atomic="true"
          className="toast"
          data-fixed-ink=""
          data-glass-skip=""
        >
          <div className="toast-island" data-tone={tone} data-glass-host="">
            {/* Refract the wallpaper without drawing labels from the page below. */}
            <ControlGlass
              moving
              swell={false}
              blur={SURFACE_CARD.blur}
              backdrop=".app"
              except=".app > :not(.wallpaper-frame, .scrim)"
            />
            <span className="toast-content" key={id}>
              <span className="toast-mark" aria-hidden="true">
                <Icon
                  size={16}
                  strokeWidth={2.6}
                  className={tone === "checking" ? "spin" : ""}
                />
              </span>
              <span className="toast-message">{text}</span>
              {item?.name && <span className="toast-name">{item.name}</span>}
              {item?.detail && <span className="sr-only">{item.detail}</span>}
            </span>
          </div>
        </div>
      ) : null}
    </MotionPresence>
  );
}

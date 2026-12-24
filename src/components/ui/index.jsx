import { Switch as GlassSwitch } from "../liquid-glass/controls/Switch";
import { RangeInput } from "./LiquidInputs";
import { ControlGlass, GlassSceneVisible } from "./LiquidGlass";
import { GlassLens } from "../liquid-glass/glass-lens";
import { pressWave } from "../../lib/motionFeedback";
import { ChoiceSelect } from "./ChoiceSelect";
export { ChoiceSelect } from "./ChoiceSelect";
import {
  useEffect,
  useLayoutEffect,
  useContext,
  useRef,
  useId,
  useState,
} from "react";
import { createPortal } from "react-dom";
import { X, Search, LoaderCircle, Check } from "lucide-react";
import { useStore } from "../../store";
import { MotionExitContext, MotionPresence } from "./Motion";
export function Button({ children, primary = false, busy = false, ...props }) {
  return (
    <button
      {...props}
      onPointerDown={(event) => {
        props.onPointerDown?.(event);
        if (!event.defaultPrevented && event.button === 0) pressWave(event);
      }}
      onClick={(event) => {
        if (event.detail === 0) pressWave(event);
        props.onClick?.(event);
      }}
      className={`btn ${primary ? "primary" : ""} ${props.className ?? ""}`}
      disabled={props.disabled || busy}
      aria-busy={busy || undefined}
    >
      {busy && <LoaderCircle className="spin" size={16} />} {children}
    </button>
  );
}
export function Input(props) {
  return <input {...props} className={`input ${props.className ?? ""}`} />;
}
export function MemorySlider({
  value,
  onChange,
  min = 512,
  max = 65536,
  step = 512,
  label = "内存分配",
}) {
  const safe = Math.min(max, Math.max(min, value || min));
  const gb = (safe / 1024).toFixed(safe % 1024 === 0 ? 0 : 1);
  return (
    <div className="memory-slider">
      <div className="memory-slider-head">
        <b>{safe} MB</b>
        <span>{gb} GB</span>
      </div>
      <RangeInput
        aria-label={label}
        min={min}
        max={max}
        step={step}
        value={safe}
        onChange={(event) => onChange(Number(event.target.value))}
      />
      <div className="memory-slider-scale">
        <span>{min / 1024} GB</span>
        <span>{max / 1024} GB</span>
      </div>
    </div>
  );
}
export function OptionSelect({
  value,
  options,
  onChange,
  label,
  className = "",
  disabled = false,
}) {
  return (
    <ChoiceSelect
      value={value}
      options={options}
      onValueChange={onChange}
      aria-label={label}
      className={className}
      disabled={disabled}
    />
  );
}
export function SearchInput({ value, onChange, placeholder = "搜索…" }) {
  // 中文输入法组合期间不触发检索，等 compositionend 再一次性提交最终文字，
  // 避免只输入一两个字符时被拼音中间态覆盖、看起来“搜索没反应”。
  const [draft, setDraft] = useState(value);
  const composing = useRef(false);
  const input = useRef(null);
  function clear() {
    setDraft("");
    onChange("");
    input.current?.focus();
  }
  useEffect(() => {
    setDraft(value);
  }, [value]);
  return (
    <div
      className="search"
      data-glass-host=""
      data-fixed-ink=""
      data-filled={!!draft || undefined}
      onClick={(event) => {
        if (!event.target.closest("button")) input.current?.focus();
      }}
    >
      <ControlGlass moving pulse={!!draft} />
      <Search size={16} />
      <input
        ref={input}
        aria-label={placeholder}
        value={draft}
        placeholder={placeholder}
        onCompositionStart={() => {
          composing.current = true;
        }}
        onCompositionEnd={(event) => {
          composing.current = false;
          const next = event.currentTarget.value;
          setDraft(next);
          onChange(next);
        }}
        onBlur={(event) => {
          composing.current = false;
          onChange(event.currentTarget.value);
        }}
        onKeyDown={(event) => {
          if (event.nativeEvent.isComposing || composing.current) return;
          if (event.key === "Escape" && draft) {
            event.preventDefault();
            event.stopPropagation();
            clear();
          } else if (event.key === "Enter") {
            composing.current = false;
            onChange(event.currentTarget.value);
          }
        }}
        onChange={(event) => {
          const next = event.target.value;
          setDraft(next);
          if (!composing.current) onChange(next);
        }}
      />
      {draft && (
        <button
          type="button"
          className="search-clear"
          aria-label="清空搜索"
          onMouseDown={(event) => event.preventDefault()}
          onClick={clear}
        >
          <X size={13} />
        </button>
      )}
    </div>
  );
}
export function Badge({ children, tone = "" }) {
  return <span className={`badge ${tone}`}>{children}</span>;
}
export function Chip({ children, active, onClick }) {
  return (
    <button
      className={`chip ${active ? "on" : ""}`}
      onClick={onClick}
      aria-pressed={!!active}
    >
      {children}
    </button>
  );
}
export function Switch({ on, change, label, disabled = false }) {
  const color = useStore((state) => state.settings.accent);
  const [pending, setPending] = useState(false);
  const [revision, reset] = useState(0);
  const [requested, setRequested] = useState(null);
  // The kit responds optimistically. Restore the actual value if the user
  // cancels a picker or the desktop refuses a change.
  useLayoutEffect(() => {
    if (requested === null) return;
    if (requested !== !!on) reset((value) => value + 1);
    setRequested(null);
  }, [requested, on]);

  async function update(next) {
    if (next === !!on || disabled || pending) return;
    try {
      const result = change(next);
      if (result?.then) {
        setPending(true);
        await result;
      }
    } finally {
      setPending(false);
      setRequested(next);
    }
  }

  return (
    <div className="switch" aria-busy={pending || undefined}>
      <GlassSwitch
        key={revision}
        checked={!!on}
        label={label}
        disabled={disabled || pending}
        onChange={update}
        size="sm"
        color={color}
        refraction={30}
        lensScale={1.55}
        knobBounce={0.32}
      />
    </div>
  );
}
export function Card({ children, className = "" }) {
  return <div className={`card ${className}`}>{children}</div>;
}
export function Tabs({ items, value, onChange }) {
  const visible = useContext(GlassSceneVisible);
  return (
    <div className="tabs motion-tabs" role="tablist" data-glass-host="">
      {visible && <GlassLens value={value} />}
      {items.map((t) => (
        <button
          key={t}
          role="tab"
          data-guide-tab={t}
          data-fixed-ink={t === value ? "" : undefined}
          aria-selected={t === value}
          className={t === value ? "on" : ""}
          onClick={() => onChange(t)}
        >
          {t === value && (
            <span data-glass-highlight="" aria-hidden="true">
              <span className="tab-rest-glass" data-glass-host="">
                <ControlGlass
                  moving
                  swell={false}
                  except="[data-glass-highlight]"
                />
              </span>
            </span>
          )}
          <span className="relative">{t}</span>
        </button>
      ))}
    </div>
  );
}
export function Select({ value, options, change, label }) {
  return (
    <ChoiceSelect
      className="input"
      aria-label={label}
      value={value}
      onValueChange={(selectedValue) => change(selectedValue)}
    >
      {options.map((o) => (
        <option key={o.value} value={o.value}>
          {o.label}
        </option>
      ))}
    </ChoiceSelect>
  );
}
export function Field({ label, hint, children }) {
  return (
    <label className="field">
      <span>{label}</span>
      {children}
      {hint && <small>{hint}</small>}
    </label>
  );
}
export function Row({ title, hint, children }) {
  return (
    <div className="setting-row">
      <div className="setting-label">
        <b>{title}</b>
        {hint && <small>{hint}</small>}
      </div>
      <div className="setting-row-controls">{children}</div>
    </div>
  );
}
export function Empty({ title, detail, children }) {
  return (
    <div className="empty">
      <div className="empty-icon">◇</div>
      <h3>{title}</h3>
      <p>{detail}</p>
      {children}
    </div>
  );
}
export function Modal({
  title,
  children,
  footer,
  wide = false,
  className = "",
  onClose,
  hideCloseButton = false,
  closeDisabled = false,
}) {
  const hide = useStore((s) => s.hide);
  const exiting = useContext(MotionExitContext);
  const [selfExiting, setSelfExiting] = useState(false);
  const exitTimer = useRef(0);
  const rawClose = onClose ?? hide;
  const close = () => {
    if (exiting || selfExiting || closeDisabled) return;
    if (!onClose) {
      rawClose();
      return;
    }
    const reduced =
      typeof window !== "undefined" &&
      window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
    if (reduced) {
      rawClose();
      return;
    }
    setSelfExiting(true);
    window.clearTimeout(exitTimer.current);
    exitTimer.current = window.setTimeout(() => {
      exitTimer.current = 0;
      rawClose();
    }, 210);
  };
  const closeRef = useRef(close);
  const ref = useRef(null);
  const id = useId();
  useEffect(() => {
    closeRef.current = close;
  }, [close]);
  useEffect(() => () => window.clearTimeout(exitTimer.current), []);
  useEffect(() => {
    const before = document.activeElement;
    (
      ref.current?.querySelector(
        "input:not(:disabled),button:not(:disabled),select:not(:disabled)",
      ) ?? ref.current
    )?.focus();
    const key = (e) => {
      if (e.key === "Escape" && !e.isComposing) closeRef.current();
      if (e.key === "Tab") {
        const a = Array.from(
          ref.current?.querySelectorAll(
            'button:not(:disabled),input:not(:disabled),select:not(:disabled),[tabindex="0"]',
          ) ?? [],
        );
        if (!a.length) {
          e.preventDefault();
        } else if (
          e.shiftKey &&
          (document.activeElement === a[0] ||
            document.activeElement === ref.current)
        ) {
          e.preventDefault();
          a.at(-1)?.focus();
        } else if (!e.shiftKey && document.activeElement === a.at(-1)) {
          e.preventDefault();
          a[0]?.focus();
        }
      }
    };
    document.addEventListener("keydown", key);
    return () => {
      document.removeEventListener("keydown", key);
      before?.focus();
    };
  }, []);
  return createPortal(
    <div
      className={`overlay ${exiting || selfExiting ? "is-exiting" : ""}`}
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) close();
      }}
    >
      <div
        className={`modal ${wide ? "wide" : ""} ${className}`}
        ref={ref}
        role="dialog"
        tabIndex={-1}
        aria-modal="true"
        aria-labelledby={id}
      >
        <header>
          <h2 id={id}>{title}</h2>
          {!hideCloseButton && (
            <button
              aria-label="关闭弹窗"
              disabled={closeDisabled}
              onClick={close}
            >
              <X size={18} />
            </button>
          )}
        </header>
        <div className="modal-body">
          {children}
        </div>
        {footer && <footer>{footer}</footer>}
      </div>
    </div>,
    document.querySelector(".app") ?? document.body,
  );
}
export function Toast() {
  const msg = useStore((s) => s.message);
  useEffect(() => {
    if (msg) {
      const t = setTimeout(() => useStore.setState({ message: "" }), 5000);
      return () => clearTimeout(t);
    }
  }, [msg]);
  return (
    <MotionPresence toast>
      {msg ? (
        <div
          role="status"
          className="toast"
          onClick={() => useStore.setState({ message: "" })}
        >
          <Check size={16} />
          <span className="toast-message">{msg}</span>
        </div>
      ) : null}
    </MotionPresence>
  );
}
export function ProgressBar({ done, total, active = true }) {
  const safeTotal = Number(total) || 0;
  const safeDone = Number(done) || 0;
  const indeterminate = active && (safeTotal <= 0 || safeDone <= 0);
  const percent = indeterminate
    ? 0
    : Math.max(0, Math.min(100, (safeDone / Math.max(1, safeTotal)) * 100));
  return (
    <div
      className={`progress-bar${indeterminate ? " indeterminate" : ""}${active ? " active" : ""}`}
      role="progressbar"
      aria-label="任务进度"
      aria-valuemin={0}
      aria-valuemax={Math.max(1, safeTotal)}
      aria-valuenow={indeterminate ? undefined : safeDone}
    >
      <i style={indeterminate ? undefined : { width: `${percent.toFixed(2)}%` }} />
    </div>
  );
}
export function Tooltip({ children, text }) {
  return <span title={text}>{children}</span>;
}
export function Skeleton() {
  return <div className="skeleton" aria-label="正在加载" />;
}
export const Segmented = Tabs;

import { useLayoutEffect, useRef, useState } from "react";
import { followGlass } from "../liquid-glass/glass-layer";
import { useGlassCap } from "../liquid-glass/controls/Checkbox";
import { PRESS, sliderOptics } from "../liquid-glass/controls/glass/physics";
import { ControlGlass } from "./LiquidGlass";
import { useStore } from "../../store";

// Shared by the cap and the switch. Keep the track sharp as the lens settles.
PRESS.omega = 19;
sliderOptics.restRefraction = 26;
sliderOptics.frostBlur = 0;
sliderOptics.blurCenter = 0;
sliderOptics.blurEdge = 1;
sliderOptics.refraction = 49;

export function ChoiceInput({ type, checked, ...props }) {
  const input = useRef(null);
  const accent = useStore((state) => state.settings.accent);
  const radio = type === "radio";
  // The kit draws the fill, mark and refraction together under a spring-loaded
  // cap. Read the label as well so pressing its text depresses the same lens.
  const cap = useGlassCap({
    box: 18,
    radius: radio ? 50 : 30,
    on: checked,
    pressed: () => {
      const node = input.current;
      return (
        !!node &&
        !node.disabled &&
        (node.matches(":active") || !!node.closest("label:active"))
      );
    },
    swell: 1.25,
    color: accent,
    drawMark(ctx, progress, x, y, size, tokens) {
      ctx.translate(x, y);
      ctx.scale(size / 24, size / 24);
      ctx.beginPath();
      if (radio) {
        ctx.fillStyle = tokens.text;
        ctx.arc(0, 0, 5 * progress, 0, Math.PI * 2);
        ctx.fill();
      } else {
        ctx.strokeStyle = tokens.text;
        ctx.lineWidth = 3;
        ctx.lineCap = ctx.lineJoin = "round";
        ctx.moveTo(-6, 0);
        ctx.lineTo(-2, 4);
        ctx.lineTo(6, -5);
        ctx.stroke();
      }
    },
  });
  return (
    <span
      className="liquid-choice-input"
      data-shape={type}
      data-theme="dark"
      aria-disabled={props.disabled || undefined}
    >
      {cap}
      <input {...props} ref={input} type={type} checked={checked} />
    </span>
  );
}

export function RangeInput({
  className,
  trackClassName = "",
  value,
  defaultValue,
  min = 0,
  max = 100,
  onInput,
  ...props
}) {
  const slider = useRef(null);
  const track = useRef(null);
  const [dragging, setDragging] = useState(false);
  function updateTrack() {
    const span = Number(max) - Number(min);
    const position =
      span > 0 ? (slider.current.valueAsNumber - Number(min)) / span : 0;
    const previous = track.current.style.getPropertyValue("--range-position");
    if (previous !== String(position)) {
      track.current.style.setProperty("--range-position", String(position));
      if (previous) followGlass(track.current);
    }
  }
  useLayoutEffect(() => {
    if (value == null && defaultValue != null)
      slider.current.value = String(defaultValue);
    updateTrack();
  }, [value, defaultValue, min, max]);
  useLayoutEffect(() => {
    if (!dragging) return;
    const stop = () => setDragging(false);
    window.addEventListener("pointerup", stop);
    window.addEventListener("pointercancel", stop);
    window.addEventListener("blur", stop);
    return () => {
      window.removeEventListener("pointerup", stop);
      window.removeEventListener("pointercancel", stop);
      window.removeEventListener("blur", stop);
    };
  }, [dragging]);
  const input = (
    <input
      {...props}
      ref={slider}
      type="range"
      min={min}
      max={max}
      value={value}
      defaultValue={defaultValue}
      onInput={(event) => {
        updateTrack();
        onInput?.(event);
      }}
    />
  );
  return (
    <span
      className={`liquid-range ${className ?? ""}`}
      data-dragging={dragging || undefined}
      ref={track}
      onPointerDown={(e) => {
        if (e.button === 0 && !props.disabled) setDragging(true);
      }}
      onLostPointerCapture={() => setDragging(false)}
    >
      <span
        className={"liquid-range-track " + trackClassName}
        aria-hidden="true"
      />
      <span
        className="liquid-range-thumb"
        data-glass-host=""
        aria-hidden="true"
      >
        <ControlGlass
          moving
          trigger=".liquid-range"
          disabled={props.disabled}
          blur={0}
        />
      </span>
      {input}
    </span>
  );
}

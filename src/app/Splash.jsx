import { memo, useEffect, useState } from "react";
import icon from "../assets/kxl-256.png";

export const KxlMark = memo(function KxlMark({ animated = false, playing = true }) {
  if (!animated) {
    return (
      <img
        className="kxl-mark kxl-mark-static"
        src={icon}
        alt="KXL 棱晶 K 图标"
        decoding="async"
        draggable={false}
      />
    );
  }
  return (
    <div
      className={`kxl-mark animated${playing ? " playing" : ""}`}
      role="img"
      aria-label="KXL 棱晶 K 图标"
    >
      <div className="prism-facets" aria-hidden="true">
        {["stem", "upper", "lower"].map((part, n) => (
          <img
            key={part}
            className={`prism-facet facet-${n}`}
            src={icon}
            alt=""
            decoding="async"
            draggable={false}
          />
        ))}
      </div>
      <img
        className="prism-base"
        src={icon}
        alt=""
        decoding="async"
        draggable={false}
      />
      <svg
        className="prism-outline"
        viewBox="0 0 1254 1254"
        fill="none"
        stroke="var(--brand-green)"
        strokeWidth="3"
        aria-hidden="true"
      >
        <path
          className="prism-edge edge-stem"
          pathLength="100"
          d="M251 172 468 303V520L251 705V1128L475 1004V734M251 172V705"
        />
        <path
          className="prism-edge edge-upper"
          pathLength="100"
          d="M475 518 803 224 1096 167 634 600 475 518V734L634 600"
        />
        <path
          className="prism-edge edge-lower"
          pathLength="100"
          d="M634 600 770 641 1096 966 1096 1154 800 1078 475 734M770 641 1096 966"
        />
      </svg>
      <div className="prism-sweep-mask" aria-hidden="true">
        <div className="prism-sweep" />
      </div>
    </div>
  );
});

export const Splash = memo(function Splash({ ready, finish }) {
  const [elapsed, setElapsed] = useState(false);
  const [exit, setExit] = useState(false);
  useEffect(() => {
    // Also finish when animations are disabled or interrupted by the host.
    const reduced = matchMedia("(prefers-reduced-motion: reduce)").matches;
    const timer = setTimeout(() => setElapsed(true), reduced ? 0 : 1100);
    return () => clearTimeout(timer);
  }, []);
  useEffect(() => {
    if (!ready || !elapsed || new URLSearchParams(location.search).has("holdSplash")) return;
    setExit(true);
    const timer = setTimeout(finish, matchMedia("(prefers-reduced-motion: reduce)").matches ? 0 : 160);
    return () => clearTimeout(timer);
  }, [ready, elapsed, finish]);
  return (
    <div
      className={`splash armed${exit ? " exit" : ""}`}
      onAnimationEnd={(event) => {
        if (event.animationName === "prism-shine") setElapsed(true);
      }}
      role="status"
      aria-label="KXL 启动动画"
    >
      <div className="splash-center">
        <KxlMark animated />
      </div>
    </div>
  );
});

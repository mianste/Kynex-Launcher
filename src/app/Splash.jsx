import { memo, useEffect, useState } from "react";
import icon from "../assets/kxl-icon.png";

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
  const [armed, setArmed] = useState(false);
  const [elapsed, E] = useState(false);
  const [exit, X] = useState(false);
  useEffect(() => {
    let active = true;
    let raf1 = 0;
    let raf2 = 0;
    let fired = false;
    const arm = () => {
      if (!active || fired) return;
      fired = true;
      raf1 = requestAnimationFrame(() => {
        raf2 = requestAnimationFrame(() => {
          if (active) setArmed(true);
        });
      });
    };
    const img = new Image();
    img.src = icon;
    const safety = window.setTimeout(arm, 180);
    img
      .decode()
      .catch(() => {})
      .finally(() => {
        window.clearTimeout(safety);
        arm();
      });
    return () => {
      active = false;
      window.clearTimeout(safety);
      cancelAnimationFrame(raf1);
      cancelAnimationFrame(raf2);
    };
  }, []);
  useEffect(() => {
    if (!armed) return;
    const t = setTimeout(() => E(true), 1620);
    return () => clearTimeout(t);
  }, [armed]);
  useEffect(() => {
    if (
      ready &&
      elapsed &&
      !new URLSearchParams(location.search).has("holdSplash")
    ) {
      X(true);
      const t = setTimeout(finish, 260);
      return () => clearTimeout(t);
    }
  }, [ready, elapsed, finish]);
  return (
    <div
      className={`splash ${armed ? "armed" : ""} ${exit ? "exit" : ""}`}
      role="status"
      aria-label="KXL 启动动画"
    >
      <div className="splash-center">
        <KxlMark animated playing={armed} />
      </div>
    </div>
  );
});

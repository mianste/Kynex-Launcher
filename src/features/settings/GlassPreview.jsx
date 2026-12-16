import { useState } from "react";
import { Boxes, ChevronDown, Layers3 } from "lucide-react";
import { GlassCard } from "../../components/liquid-glass/glass-card";
import { useStore } from "../../store";
import { RELEASE } from "../../lib/release";

const colours = ["blue", "orange", "green", "pink", "yellow", "purple"];
const previewOptics = {
  bendMode: "bezel",
  refraction: -2,
  bendDepth: 0.42,
  dispersion: 0.18,
  rimShine: 0.6,
};

function ColourRow({ reverse = false }) {
  return (
    <div
      data-glass-marquee=""
      className="flex w-max"
      style={{
        "--glass-marquee-duration": reverse ? "48s" : "40s",
        animationDelay: reverse ? "-1.9s" : "-5s",
        animationDirection: reverse ? "reverse" : undefined,
      }}
    >
      {[0, 1].map((half) => (
        <div className="flex gap-3 pr-3" key={half}>
          {Array.from({ length: 12 }, (_, i) => (
            <span
              key={i}
              className="h-12 w-24 shrink-0 rounded-full"
              style={{
                background: `var(--glass-demo-${colours[(i + (reverse ? 3 : 0)) % 6]})`,
              }}
            />
          ))}
        </div>
      ))}
    </div>
  );
}

export function GlassPreview() {
  const [open, setOpen] = useState(false);
  const count = useStore((state) => state.instances.length);
  return (
    <details
      className="glass-preview"
      onToggle={(event) => setOpen(event.currentTarget.open)}
    >
      <summary>
        液态玻璃预览 <ChevronDown size={15} />
      </summary>
      {open && (
        <div className="glass-preview-stage" data-fixed-ink="">
          <div className="glass-preview-colours" aria-hidden="true">
            <ColourRow />
            <ColourRow reverse />
          </div>
          <GlassCard
            live
            tint={0.38}
            blur={0}
            optics={previewOptics}
            className="flex size-44 flex-col justify-between rounded-[28px] p-4"
          >
            <div>
              <div className="flex items-center gap-1 text-[13px] font-semibold">
                <Layers3 size={14} /> 本地实例
              </div>
              <div className="mt-0.5 text-[44px] font-light leading-none tracking-tight">
                {count}
              </div>
            </div>
            <div className="text-[12px] font-semibold leading-snug">
              <Boxes size={16} className="mb-1" />
              Kynex Launcher
              <div className="opacity-60">{RELEASE.displayVersion}</div>
            </div>
          </GlassCard>
        </div>
      )}
    </details>
  );
}

import { useLayoutEffect } from "react";
// Cut only the floating panel's footprint out of the foreground beneath it.
// The page keeps its size and position; the wallpaper remains visible through
// the assistant even at zero opacity, without a second layer of page text.
export function useAssistantOcclusion(panel, open) {
  useLayoutEffect(() => {
    if (!open || !panel.current) return;
    const touched = new Set();
    let frame = 0;
    const resize = new ResizeObserver(() => schedule());
    const clear = (element) => {
      if (!element.dataset.assistantObscured) return;
      delete element.dataset.assistantObscured;
      element.style.removeProperty("--assistant-cutout");
    };
    function update() {
      frame = 0;
      const surface = panel.current;
      if (!surface) return;
      const box = surface.getBoundingClientRect();
      const radius =
        (parseFloat(getComputedStyle(surface).borderTopLeftRadius) || 20) + 1;
      const pending = new Map();
      const layers = document.querySelectorAll(
        ".app > .nav,.app > .top-navigation > .nav,.app > .page-content,.app > .music-shell,.app > .taskbar",
      );
      const present = new Set(layers);
      for (const old of touched)
        if (!present.has(old)) {
          resize.unobserve(old);
          pending.set(old, null);
          touched.delete(old);
        }
      for (const layer of layers) {
        if (!touched.has(layer)) {
          touched.add(layer);
          resize.observe(layer);
        }
        const r = layer.getBoundingClientRect();
        if (
          !r.width ||
          !r.height ||
          box.right <= r.left ||
          box.left >= r.right ||
          box.bottom <= r.top ||
          box.top >= r.bottom
        ) {
          pending.set(layer, null);
          continue;
        }
        const scaleX = layer.offsetWidth / r.width;
        const scaleY = layer.offsetHeight / r.height;
        const left = (box.left - r.left - 1) * scaleX;
        const top = (box.top - r.top - 1) * scaleY;
        const right = (box.right - r.left + 1) * scaleX;
        const bottom = (box.bottom - r.top + 1) * scaleY;
        const rx = radius * scaleX;
        const ry = radius * scaleY;
        // Leave the layer's own edge and shadow intact outside the cutout
        // without creating oversized clip bounds that disrupt GPU rounding.
        const pad = 64;
        const maxX = layer.offsetWidth + pad;
        const maxY = layer.offsetHeight + pad;
        const path = `M${-pad} ${-pad}H${maxX}V${maxY}H${-pad}Z M${left + rx} ${top}H${right - rx}Q${right} ${top} ${right} ${top + ry}V${bottom - ry}Q${right} ${bottom} ${right - rx} ${bottom}H${left + rx}Q${left} ${bottom} ${left} ${bottom - ry}V${top + ry}Q${left} ${top} ${left + rx} ${top}Z`;
        pending.set(layer, `path(evenodd, "${path}")`);
      }
      // Avoid invalidating the underlying page between geometry reads.
      for (const [layer, cutout] of pending) {
        if (!cutout) {
          clear(layer);
          continue;
        }
        if (layer.style.getPropertyValue("--assistant-cutout") === cutout) continue;
        layer.style.setProperty("--assistant-cutout", cutout);
        layer.dataset.assistantObscured = "true";
      }
    }
    function schedule(event) {
      if (event?.target instanceof Node && panel.current?.contains(event.target)) return;
      if (!frame) frame = requestAnimationFrame(update);
    }
    resize.observe(panel.current);
    const mutations = new MutationObserver(schedule);
    const app = panel.current.closest(".app");
    if (app) mutations.observe(app, { childList: true });
    window.addEventListener("resize", schedule);
    window.addEventListener("scroll", schedule, true);
    window.addEventListener("animationend", schedule, true);
    update();
    return () => {
      cancelAnimationFrame(frame);
      resize.disconnect();
      mutations.disconnect();
      window.removeEventListener("resize", schedule);
      window.removeEventListener("scroll", schedule, true);
      window.removeEventListener("animationend", schedule, true);
      touched.forEach(clear);
    };
  }, [open, panel]);
}

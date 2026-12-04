import { useEffect } from "react";

const WAVE_SELECTOR = [
  ".chip",
  ".nav > button",
  ".settings-nav button",
  ".choice-trigger",
  ".choice-option",
  ".taskbar button",
  ".music-main",
  ".music-quick-play",
  ".tabs button",
  ".source-tabs button",
  ".loader-grid > button",
  ".version-options > button",
  ".home-launch-button",
  ".home-launch-options",
  ".home-account-trigger",
  ".home-menu-row",
  ".theme-choices button",
  ".window-presets button",
  ".music-platform-grid > button",
  ".native-song",
  ".wardrobe-card-select",
  ".wardrobe-front-back button",
  ".modal > header > button",
  ".window-controls > button",
  ".toolbox-thread-preset",
  ".music-sidebar button",
  ".music-track-main",
  ".assistant-context-tags button",
  ".agent-actions button",
].join(",");

// Subtle magnetic micro-pull (pure motion, zero mouse lighting).
const MAGNETIC_SELECTOR = [
  ".home-launch-button",
  ".assistant-orb",
  ".color-dots button",
].join(",");

// Diamond micro-sparkle burst on click/toggle.
const SPARK_SELECTOR = [
  ".btn.primary",
  ".home-launch-button",
  ".loader-grid > button",
  ".switch",
  ".color-dots button",
  ".tabs button",
  ".chip",
  ".choice-option",
  ".settings-nav button",
  ".theme-choices button",
  ".window-presets button",
  ".home-menu-row",
  ".resource-enable-button",
  ".toolbox-thread-preset",
  ".music-sidebar button",
].join(",");

// Tactile pure-scale elastic rebound on card/tile/preset click (no vertical text jump).
const REBOUND_SELECTOR = [
  ".loader-grid > button",
  ".theme-choices button",
  ".window-presets button",
  ".toolbox-thread-preset",
  ".chip",
  ".music-platform-grid > button",
].join(",");

// Selective jump/hop targets (PURE icon/graphic controls only — NEVER text).
const SELECTIVE_HOP_CLICK_SELECTOR = [
  ".home-launch-button",
  ".assistant-orb",
  ".color-dots button",
  ".nav > button",
  ".music-quick-play",
].join(",");

const PURE_GRAPHIC_HOP_SELECTOR = [
  ".assistant-orb",
  ".color-dots button",
  ".music-quick-play",
].join(",");

const DROPDOWN_TRIGGER_SELECTOR = [
  ".choice-trigger",
  ".instance-select-trigger",
  ".home-account-trigger",
  ".home-launch-options",
  ".resource-version-games summary",
].join(",");

const SELECTIVE_HOP_HOVER_SELECTOR = [
  ".nav > button",
  ".home-launch-button",
  ".assistant-orb",
  ".music-edge-dock",
  ".color-dots button",
  ".choice-trigger",
  ".instance-select-trigger",
  ".home-account-trigger",
  ".resource-version-games summary",
].join(",");

const HOP_ICON_SELECTOR = [
  ":scope > svg:not(.spin)",
  ".music-disc > svg",
  ".logo",
].join(",");

const SCROLL_REVEAL_SELECTOR = [
  ".instance-card",
  ".project-card",
  ".project-result-row",
  ".news-card",
  ".account-card",
  ".wardrobe-card",
  ".resource-row",
  ".version-row",
  ".server-row",
  ".help-grid .card",
  ".toolbox-card",
  ".toolbox-metric",
  ".toolbox-task-item",
  ".music-track",
  ".native-song",
  ".setting-row",
].join(",");

function reducedMotion() {
  return Boolean(
    window.matchMedia?.("(prefers-reduced-motion: reduce)").matches,
  );
}

const activeHops = new WeakMap();

function runCompositeHop(el, keyframes, duration) {
  if (reducedMotion() || !el?.animate) return;
  const previous = activeHops.get(el);
  if (previous) {
    try {
      previous.cancel();
    } catch {
      /* ignore */
    }
  }
  try {
    const anim = el.animate(keyframes, {
      duration,
      easing: "cubic-bezier(0.22, 1, 0.36, 1)",
      composite: "add",
    });
    activeHops.set(el, anim);
    anim.finished
      .catch(() => {})
      .finally(() => {
        if (activeHops.get(el) === anim) activeHops.delete(el);
      });
  } catch {
    /* ignore */
  }
}

export function hopControl(el, lift = 6) {
  if (!el || el.disabled) return;
  runCompositeHop(
    el,
    [
      { transform: "translateY(0px) scale(1, 1)", offset: 0 },
      { transform: "translateY(1.5px) scale(1.04, 0.93)", offset: 0.16 },
      { transform: `translateY(${-lift}px) scale(0.96, 1.05)`, offset: 0.48 },
      { transform: "translateY(1px) scale(1.015, 0.98)", offset: 0.78 },
      { transform: "translateY(0px) scale(1, 1)", offset: 1 },
    ],
    410,
  );
}

export function hopIcon(el, lift = 6, tilt = -6) {
  if (!el) return;
  runCompositeHop(
    el,
    [
      { transform: "translateY(0px) scale(1, 1) rotate(0deg)", offset: 0 },
      { transform: "translateY(1.5px) scale(1.07, 0.91) rotate(0deg)", offset: 0.16 },
      {
        transform: `translateY(${-lift}px) scale(0.95, 1.1) rotate(${tilt}deg)`,
        offset: 0.46,
      },
      { transform: "translateY(1px) scale(1.03, 0.96) rotate(3deg)", offset: 0.76 },
      { transform: "translateY(0px) scale(1, 1) rotate(0deg)", offset: 1 },
    ],
    430,
  );
}

// One-shot compositor wave animation on pointer click.
export function pressWave(event, button = event.currentTarget) {
  if (reducedMotion()) return;
  if (button.disabled || !button.animate) return;
  const box = button.getBoundingClientRect();
  if (!box.width || !box.height) return;
  const size = Math.hypot(box.width, box.height) * 2;
  const wave = document.createElement("span");
  wave.className = "kxl-press-wave";
  wave.setAttribute("aria-hidden", "true");
  const centered = event.type === "click" && event.detail === 0;
  Object.assign(wave.style, {
    width: `${size}px`,
    height: `${size}px`,
    left: `${(centered ? box.width / 2 : event.clientX - box.left) - size / 2}px`,
    top: `${(centered ? box.height / 2 : event.clientY - box.top) - size / 2}px`,
  });
  for (const previous of button.querySelectorAll(".kxl-press-wave")) {
    previous.getAnimations().forEach((animation) => animation.cancel());
    previous.remove();
  }
  button.append(wave);
  const animation = wave.animate(
    [
      { transform: "scale(0.04)", opacity: 0.2 },
      { transform: "scale(1)", opacity: 0 },
    ],
    { duration: 420, easing: "cubic-bezier(0.16, 1, 0.3, 1)" },
  );
  animation.finished.catch(() => {}).finally(() => wave.remove());
}

// Crisp diamond micro-sparks radiating from click/check points.
function spawnPrismSparks(app, clientX, clientY, count = 5) {
  if (reducedMotion()) return;
  const appBox = app.getBoundingClientRect();
  const ox = clientX - appBox.left;
  const oy = clientY - appBox.top;
  const baseAngle = Math.random() * Math.PI * 2;
  for (let i = 0; i < count; i += 1) {
    const angle = baseAngle + (i * Math.PI * 2) / count + (Math.random() - 0.5) * 0.35;
    const dist = 16 + Math.random() * 14;
    const dx = Math.cos(angle) * dist;
    const dy = Math.sin(angle) * dist;
    const spark = document.createElement("span");
    spark.className = "kxl-spark";
    spark.setAttribute("aria-hidden", "true");
    spark.style.left = `${ox}px`;
    spark.style.top = `${oy}px`;
    app.append(spark);
    const anim = spark.animate(
      [
        {
          transform: "translate(-50%, -50%) scale(0.3) rotate(45deg)",
          opacity: 0.95,
        },
        {
          transform: `translate(calc(-50% + ${(dx * 0.7).toFixed(1)}px), calc(-50% + ${(dy * 0.7).toFixed(1)}px)) scale(1.05) rotate(135deg)`,
          opacity: 0.85,
          offset: 0.45,
        },
        {
          transform: `translate(calc(-50% + ${dx.toFixed(1)}px), calc(-50% + ${dy.toFixed(1)}px)) scale(0) rotate(225deg)`,
          opacity: 0,
        },
      ],
      {
        duration: 360 + Math.round(Math.random() * 100),
        easing: "cubic-bezier(0.16, 1, 0.3, 1)",
      },
    );
    anim.finished.catch(() => {}).finally(() => spark.remove());
  }
}

// Global motion feedback: magnetic micro-pull, diamond sparks, selective iconic hop,
// and smooth blur-to-sharp scroll glide (zero mouse lighting).
export function useMotionFeedback(root) {
  useEffect(() => {
    const app = root.current;
    if (!app) return;

    const feedback = (event) => {
      if (event.type === "pointerdown" && event.button !== 0) return;
      if (event.type === "click" && event.detail !== 0) return;
      const target = event.target;
      if (!(target instanceof Element)) return;

      if (event.type === "pointerdown") {
        const sparkHost = target.closest(SPARK_SELECTOR);
        if (sparkHost && !sparkHost.disabled && app.contains(sparkHost)) {
          spawnPrismSparks(app, event.clientX, event.clientY, 5);
        }
      }

      const button = target.closest(WAVE_SELECTOR);
      if (!button || button.classList.contains("btn") || !app.contains(button))
        return;
      pressWave(event, button);
    };

function elasticRebound(el) {
  if (!el || el.disabled) return;
  runCompositeHop(
    el,
    [
      { transform: "scale(1, 1)", offset: 0 },
      { transform: "scale(0.955, 0.965)", offset: 0.25 },
      { transform: "scale(1.028, 1.02)", offset: 0.62 },
      { transform: "scale(0.994, 0.996)", offset: 0.84 },
      { transform: "scale(1, 1)", offset: 1 },
    ],
    340,
  );
}

    // Selective hop on icons/graphic controls + tactile hop on dropdown triggers.
    const onClickHop = (event) => {
      if (reducedMotion()) return;
      const target = event.target;
      if (!(target instanceof Element)) return;
      const dropdownTrigger = target.closest(DROPDOWN_TRIGGER_SELECTOR);
      if (
        dropdownTrigger &&
        !dropdownTrigger.disabled &&
        app.contains(dropdownTrigger)
      ) {
        hopControl(dropdownTrigger, 4.5);
        const arrow = dropdownTrigger.querySelector(":scope > svg:last-of-type");
        if (arrow) hopIcon(arrow, 4, -8);
        return;
      }
      const reboundTarget = target.closest(REBOUND_SELECTOR);
      if (reboundTarget && !reboundTarget.disabled && app.contains(reboundTarget)) {
        elasticRebound(reboundTarget);
      }
      const hopTarget = target.closest(SELECTIVE_HOP_CLICK_SELECTOR);
      if (!hopTarget || hopTarget.disabled || !app.contains(hopTarget)) return;
      const icon = hopTarget.querySelector(HOP_ICON_SELECTOR);
      if (hopTarget.matches(PURE_GRAPHIC_HOP_SELECTOR)) {
        hopControl(hopTarget, hopTarget.matches(".assistant-orb") ? 7 : 5);
      } else if (icon) {
        hopIcon(icon, 6, -7);
      }
    };

    let lastHoverHost = null;
    const onPointerOver = (event) => {
      if (event.pointerType === "touch" || reducedMotion()) return;
      const target = event.target;
      if (!(target instanceof Element)) return;
      const host = target.closest(SELECTIVE_HOP_HOVER_SELECTOR);
      if (host === lastHoverHost) return;
      lastHoverHost = host && app.contains(host) ? host : null;
      if (!lastHoverHost || lastHoverHost.disabled) return;
      if (lastHoverHost.matches(".color-dots button")) {
        hopControl(lastHoverHost, 5);
        return;
      }
      if (lastHoverHost.matches(DROPDOWN_TRIGGER_SELECTOR)) {
        const arrow = lastHoverHost.querySelector(":scope > svg:last-of-type");
        if (arrow) hopIcon(arrow, 3.5, -6);
        return;
      }
      const icon = lastHoverHost.querySelector(HOP_ICON_SELECTOR);
      if (icon) hopIcon(icon, 5, -6);
    };

    // Checkboxes & radios keep crisp hop + diamond sparks on check.
    const onChange = (event) => {
      const target = event.target;
      if (
        target instanceof HTMLInputElement &&
        (target.type === "checkbox" || target.type === "radio") &&
        app.contains(target)
      ) {
        hopControl(target, target.checked ? 6 : 3);
        if (target.checked) {
          const r = target.getBoundingClientRect();
          spawnPrismSparks(app, r.left + r.width / 2, r.top + r.height / 2, 4);
        }
      }
    };

    // Pure magnetic micro-pull on compact key buttons (no lighting or glow).
    let activeMagnet = null;
    let pointerFrame = 0;
    let lastClientX = 0;
    let lastClientY = 0;

    const clearMagnet = (el) => {
      if (!el) return;
      el.style.removeProperty("--kxl-tx");
      el.style.removeProperty("--kxl-ty");
      delete el.dataset.kxlMagnet;
    };

    const applyMagnet = () => {
      pointerFrame = 0;
      if (
        !activeMagnet ||
        !activeMagnet.isConnected ||
        activeMagnet.disabled ||
        reducedMotion()
      )
        return;
      const rect = activeMagnet.getBoundingClientRect();
      if (!rect.width || !rect.height) return;
      const nx = Math.max(
        -1,
        Math.min(1, ((lastClientX - rect.left) / rect.width - 0.5) * 2),
      );
      const ny = Math.max(
        -1,
        Math.min(1, ((lastClientY - rect.top) / rect.height - 0.5) * 2),
      );
      const maxShift = activeMagnet.matches(".assistant-orb,.color-dots button")
        ? 3.2
        : 2.2;
      activeMagnet.style.setProperty("--kxl-tx", `${(nx * maxShift).toFixed(2)}px`);
      activeMagnet.style.setProperty("--kxl-ty", `${(ny * maxShift).toFixed(2)}px`);
      activeMagnet.dataset.kxlMagnet = "true";
    };

    const onPointerMove = (event) => {
      if (event.pointerType === "touch" || reducedMotion()) return;
      const target = event.target;
      const magnet =
        target instanceof Element ? target.closest(MAGNETIC_SELECTOR) : null;
      if (magnet !== activeMagnet) {
        clearMagnet(activeMagnet);
        activeMagnet = magnet && app.contains(magnet) ? magnet : null;
      }
      if (!activeMagnet) return;
      lastClientX = event.clientX;
      lastClientY = event.clientY;
      if (!pointerFrame) {
        pointerFrame = requestAnimationFrame(applyMagnet);
      }
    };

    const onPointerLeave = () => {
      clearMagnet(activeMagnet);
      activeMagnet = null;
      lastHoverHost = null;
    };

    // Smooth cinematic blur-to-sharp depth glide on scroll reveal (never hides content).
    const revealed = new WeakSet();
    let io = null;
    let observeTimer = 0;
    if (typeof IntersectionObserver !== "undefined") {
      io = new IntersectionObserver(
        (entries) => {
          if (reducedMotion()) return;
          for (const entry of entries) {
            if (!entry.isIntersecting) continue;
            const el = entry.target;
            io?.unobserve(el);
            if (revealed.has(el)) continue;
            revealed.add(el);
            if (entry.boundingClientRect.top > 120 && el.animate) {
              el.animate(
                [
                  {
                    transform: "translate3d(-10px, 10px, 0) scale(0.985)",
                    opacity: 0.4,
                  },
                  {
                    transform: "none",
                    opacity: 1,
                  },
                ],
                { duration: 280, easing: "cubic-bezier(0.22, 1, 0.36, 1)" },
              );
            }
          }
        },
        { root: app, threshold: 0.06 },
      );
      const scanReveal = () => {
        observeTimer = 0;
        if (!io || reducedMotion()) return;
        const appRect = app.getBoundingClientRect();
        for (const el of app.querySelectorAll(SCROLL_REVEAL_SELECTOR)) {
          if (revealed.has(el)) continue;
          const r = el.getBoundingClientRect();
          if (r.top <= appRect.bottom + 20) {
            revealed.add(el);
          } else {
            io.observe(el);
          }
        }
      };
      const scheduleScan = () => {
        if (observeTimer) return;
        observeTimer = window.setTimeout(scanReveal, 220);
      };
      scanReveal();
      const mo = new MutationObserver(scheduleScan);
      mo.observe(app, { childList: true, subtree: true });
      app.__kxlRevealMo = mo;
    }

    app.addEventListener("pointerdown", feedback);
    app.addEventListener("click", feedback);
    app.addEventListener("click", onClickHop);
    app.addEventListener("pointerover", onPointerOver, { passive: true });
    app.addEventListener("change", onChange);
    app.addEventListener("pointermove", onPointerMove, { passive: true });
    app.addEventListener("pointerleave", onPointerLeave, { passive: true });
    app.addEventListener("pointercancel", onPointerLeave, { passive: true });
    return () => {
      if (pointerFrame) cancelAnimationFrame(pointerFrame);
      if (observeTimer) window.clearTimeout(observeTimer);
      clearMagnet(activeMagnet);
      io?.disconnect();
      app.__kxlRevealMo?.disconnect();
      delete app.__kxlRevealMo;
      app.removeEventListener("pointerdown", feedback);
      app.removeEventListener("click", feedback);
      app.removeEventListener("click", onClickHop);
      app.removeEventListener("pointerover", onPointerOver);
      app.removeEventListener("change", onChange);
      app.removeEventListener("pointermove", onPointerMove);
      app.removeEventListener("pointerleave", onPointerLeave);
      app.removeEventListener("pointercancel", onPointerLeave);
    };
  }, [root]);
}

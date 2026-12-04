import { useLayoutEffect, useRef } from "react";
import {
  compositeInkBackground as composite,
  resolveInkDecision,
} from "./adaptiveInk";

const RGB_PATTERN =
  /^rgba?\(\s*([0-9.]+)\s*,\s*([0-9.]+)\s*,\s*([0-9.]+)(?:\s*,\s*([0-9.]+))?\s*\)$/i;
const parsedColors = new Map();

function parseRgbaFast(color) {
  if (!color || color === "transparent") return [0, 0, 0, 0];
  const cached = parsedColors.get(color);
  if (cached) return cached;
  const match = RGB_PATTERN.exec(color);
  if (!match) return null;
  const parsed = [
    Math.round(Number(match[1])),
    Math.round(Number(match[2])),
    Math.round(Number(match[3])),
    match[4] === undefined ? 255 : Math.round(Number(match[4]) * 255),
  ];
  if (parsedColors.size > 512) parsedColors.clear();
  parsedColors.set(color, parsed);
  return parsed;
}

function isIgnorableNode(node) {
  return (
    node instanceof Element &&
    (node.classList.contains("kxl-press-wave") ||
      node.classList.contains("kxl-tap-ring") ||
      node.classList.contains("kxl-spark") ||
      node.classList.contains("toast-presence"))
  );
}

function classifyMutation(records) {
  let hasRelevant = false;
  for (const record of records) {
    if (record.type === "childList") {
      for (const node of record.addedNodes) {
        if (node instanceof Element && !isIgnorableNode(node)) {
          return "immediate";
        }
        if (node.nodeType === Node.TEXT_NODE && node.textContent?.trim()) {
          hasRelevant = true;
        }
      }
      for (const node of record.removedNodes) {
        if (!isIgnorableNode(node)) hasRelevant = true;
      }
    } else if (record.type === "attributes") {
      if (!isIgnorableNode(record.target)) hasRelevant = true;
    }
  }
  return hasRelevant ? "coalesced" : "none";
}

/**
 * Pick a solid ink colour for text sitting on translucent panels.
 *
 * Runs in a layout effect for first paint, applies ink synchronously before
 * paint when new pages/sections mount (zero color flash), caches static
 * wallpaper pixels across tab switches, and batches DOM reads before writes.
 */
export function useAdaptiveText(root, wallpaper, opacity, page, theme) {
  const cachedImage = useRef();
  const cachedStatic = useRef(new Map());
  const inkDecisions = useRef(new Map());
  const lastAppearance = useRef("");
  const updateRef = useRef(null);
  const firstPageRun = useRef(true);
  useLayoutEffect(() => {
    const app = root.current;
    if (!app) return;
    let live = true;
    const canvas = document.createElement("canvas");
    canvas.width = 240;
    canvas.height = 160;
    const ctx = canvas.getContext("2d", { willReadFrequently: true });
    let colorCtx = null;
    const decisions = inkDecisions.current;
    // Explicit appearance changes should update ink immediately, without the
    // hysteresis used to stabilise text over a moving wallpaper.
    const appearance = JSON.stringify([wallpaper, opacity, theme]);
    if (lastAppearance.current !== appearance) {
      decisions.clear();
      cachedStatic.current.clear();
      lastAppearance.current = appearance;
    }
    let settlingTimer = 0;
    let warmScaleIdle = 0;
    let warmScaleTimer = 0;
    const activeBackdrop =
      app.querySelector('.wallpaper-frame[data-active="true"]') ?? app;
    const background = activeBackdrop.querySelector(".wallpaper");
    const url = background
      ? getComputedStyle(background).backgroundImage.match(
          /^url\(["']?(.*?)["']?\)$/,
        )?.[1]
      : undefined;
    if (url && cachedImage.current?.url !== url) {
      const image = new Image();
      image.crossOrigin = "anonymous";
      image.src = url;
      cachedImage.current = { url, image };
    }
    const image = url ? cachedImage.current?.image : undefined;
    const luminance = (rgb) => {
      const r = rgb[0] / 255;
      const g = rgb[1] / 255;
      const b = rgb[2] / 255;
      const lr = r <= 0.04045 ? r / 12.92 : ((r + 0.055) / 1.055) ** 2.4;
      const lg = g <= 0.04045 ? g / 12.92 : ((g + 0.055) / 1.055) ** 2.4;
      const lb = b <= 0.04045 ? b / 12.92 : ((b + 0.055) / 1.055) ** 2.4;
      return lr * 0.2126 + lg * 0.7152 + lb * 0.0722;
    };
    const rgba = (color) => {
      const fast = parseRgbaFast(color);
      if (fast) return fast;
      if (!colorCtx) {
        const colorCanvas = document.createElement("canvas");
        colorCanvas.width = colorCanvas.height = 1;
        colorCtx = colorCanvas.getContext("2d", { willReadFrequently: true });
      }
      colorCtx.clearRect(0, 0, 1, 1);
      colorCtx.fillStyle = color;
      colorCtx.fillRect(0, 0, 1, 1);
      const value = [...colorCtx.getImageData(0, 0, 1, 1).data];
      if (parsedColors.size > 512) parsedColors.clear();
      parsedColors.set(color, value);
      return value;
    };
    const update = (immediate = false) => {
      if (!live || document.hidden) return;
      const box = app.getBoundingClientRect();
      if (!box.width || !box.height) return;
      const viewportWidth = window.innerWidth;
      const viewportHeight = window.innerHeight;
      const height = Math.max(
        1,
        Math.round((canvas.width * box.height) / box.width),
      );
      if (canvas.height !== height) {
        canvas.height = height;
      }
      const frame = activeBackdrop.querySelector(".wallpaper-video");
      let pixels;
      try {
        const isVideo = Boolean(frame && frame.videoWidth);
        const source = isVideo
          ? frame
          : image?.complete && image.naturalWidth
            ? image
            : null;
        const width = isVideo ? source.videoWidth : source?.naturalWidth;
        const sourceHeight = isVideo
          ? source.videoHeight
          : source?.naturalHeight;
        if (source && width && sourceHeight && wallpaper !== "plain") {
          const sampleForScale = (settledScale) => {
            const sampleKey = isVideo
              ? ""
              : `${url}|${canvas.width}x${canvas.height}|${Math.round(box.width)}x${Math.round(box.height)}|${settledScale}`;
            if (!isVideo && cachedStatic.current.has(sampleKey)) {
              return cachedStatic.current.get(sampleKey);
            }
            const wallpaperBox = {
              left: box.left - (box.width * (settledScale - 1)) / 2,
              top: box.top - (box.height * (settledScale - 1)) / 2,
              width: box.width * settledScale,
              height: box.height * settledScale,
            };
            const scale = Math.max(
              wallpaperBox.width / width,
              wallpaperBox.height / sourceHeight,
            );
            const sx = canvas.width / box.width;
            const sy = canvas.height / box.height;
            ctx.clearRect(0, 0, canvas.width, canvas.height);
            ctx.drawImage(
              source,
              (wallpaperBox.left -
                box.left +
                (wallpaperBox.width - width * scale) / 2) *
                sx,
              (wallpaperBox.top -
                box.top +
                (wallpaperBox.height - sourceHeight * scale) / 2) *
                sy,
              width * scale * sx,
              sourceHeight * scale * sy,
            );
            const sampled = ctx.getImageData(
              0,
              0,
              canvas.width,
              canvas.height,
            ).data;
            if (!isVideo) {
              if (cachedStatic.current.size >= 4) {
                cachedStatic.current.clear();
              }
              cachedStatic.current.set(sampleKey, sampled);
            }
            return sampled;
          };
          const settledScale = app.classList.contains("page-home") ? 1 : 1.045;
          pixels = sampleForScale(settledScale);
          // Pre-warm the alternate scale (Home 1 <-> subpages 1.045) in idle time
          // so the very first switch off Home never stalls on drawImage + getImageData.
          if (!isVideo && !warmScaleIdle && !warmScaleTimer) {
            const alternateScale = settledScale === 1 ? 1.045 : 1;
            const alternateKey = `${url}|${canvas.width}x${canvas.height}|${Math.round(box.width)}x${Math.round(box.height)}|${alternateScale}`;
            if (!cachedStatic.current.has(alternateKey)) {
              const warmAlternate = () => {
                warmScaleIdle = 0;
                warmScaleTimer = 0;
                if (!live || document.hidden) return;
                try {
                  sampleForScale(alternateScale);
                } catch {
                  /* ignore */
                }
              };
              if (window.requestIdleCallback) {
                warmScaleIdle = window.requestIdleCallback(warmAlternate, {
                  timeout: 800,
                });
              } else {
                warmScaleTimer = window.setTimeout(warmAlternate, 120);
              }
            }
          }
        }
        if (!source && url && image && !image.complete) return;
      } catch {
        /* An unavailable/tinted video frame falls back to the theme surface. */
      }
      const styles = new Map();
      const style = (node) => {
        let value = styles.get(node);
        if (!value) {
          value = getComputedStyle(node);
          styles.set(node, value);
        }
        return value;
      };
      const appStyle = style(app);
      const base = rgba(appStyle.getPropertyValue("--bg").trim()).slice(0, 3);
      const lightInk = appStyle.getPropertyValue("--adaptive-light-ink").trim();
      const darkInk = appStyle.getPropertyValue("--adaptive-dark-ink").trim();
      const themeInk =
        luminance(rgba(appStyle.getPropertyValue("--text").trim()).slice(0, 3)) >
        0.179
          ? "light"
          : "dark";
      const isPageHome = app.classList.contains("page-home");
      const hasAnimatedScrim =
        app.hasAttribute("data-default-wallpaper") ||
        document.documentElement.hasAttribute("data-holiday");
      const backdropLayers = [
        ...app.querySelectorAll(":scope > .scrim, :scope > .ui-tint"),
      ]
        .filter((layer) => {
          const s = style(layer);
          return s.display !== "none" && s.visibility !== "hidden";
        })
        .map((layer) => {
          const s = style(layer);
          const settledOpacity =
            hasAnimatedScrim && layer.classList.contains("scrim")
              ? isPageHome
                ? 0
                : 1
              : Number(s.opacity);
          return {
            color: rgba(s.backgroundColor),
            opacity: settledOpacity,
          };
        });
      const seen = new Set();
      const toReset = [];
      const toApply = [];
      const now = performance.now();
      const range = document.createRange();
      const candidates = app.querySelectorAll(
        "h1,h2,h3,h4,h5,p,small,b,strong,label,time,button,span,div,li,a,summary,dt,dd,td,th,pre,code,input,textarea,figcaption,output",
      );
      // Phase 1: Read geometry and computed styles without mutating the DOM.
      for (const node of candidates) {
        const button = node.closest("button");
        if (button && button !== node) {
          if (node.dataset.adaptiveInk) toReset.push(node);
          continue;
        }
        if (
          node.closest(
            ".page-leaving,.switch,.project-icon,.music-artwork,.native-qr,.color-dots,[data-fixed-ink]",
          )
        ) {
          continue;
        }
        const field =
          node instanceof HTMLInputElement ||
          node instanceof HTMLTextAreaElement;
        if (
          field &&
          node instanceof HTMLInputElement &&
          !["text", "search", "password", "email", "url", "number"].includes(
            node.type,
          )
        )
          continue;
        const elRect = node.getBoundingClientRect();
        if (
          elRect.width <= 0 ||
          elRect.height <= 0 ||
          elRect.right <= Math.max(0, box.left) ||
          elRect.left >= Math.min(viewportWidth, box.right) ||
          elRect.bottom <= Math.max(0, box.top) ||
          elRect.top >= Math.min(viewportHeight, box.bottom)
        ) {
          continue;
        }
        let textNodes;
        if (!field) {
          if (node instanceof HTMLButtonElement) {
            textNodes = [];
            const walker = document.createTreeWalker(
              node,
              NodeFilter.SHOW_TEXT,
            );
            while (walker.nextNode()) {
              if (walker.currentNode.textContent?.trim()) {
                textNodes.push(walker.currentNode);
              }
            }
          } else {
            textNodes = [];
            for (const child of node.childNodes) {
              if (child.nodeType === Node.TEXT_NODE && child.textContent?.trim())
                textNodes.push(child);
            }
          }
          if (!textNodes.length) continue;
        }
        const rawRects = field
          ? [node.getBoundingClientRect()]
          : textNodes.flatMap((text) => {
              range.selectNodeContents(text);
              return [...range.getClientRects()];
            });
        const rects = rawRects.filter(
          (rect) =>
            rect.width > 0 &&
            rect.height > 0 &&
            rect.right > Math.max(0, box.left) &&
            rect.left < Math.min(viewportWidth, box.right) &&
            rect.bottom > Math.max(0, box.top) &&
            rect.top < Math.min(viewportHeight, box.bottom),
        );
        if (!rects.length) continue;
        seen.add(node);
        const samples = [];
        const isPageTitle =
          node.tagName === "H1" &&
          Boolean(node.closest(".page-head, .agent-panel > header"));
        for (const rect of rects) {
          const sampleWidth = isPageTitle
            ? Math.min(box.right - rect.left, Math.max(rect.width, 220))
            : rect.width;
          for (let y = 0; y < 3; y += 1) {
            for (let x = 0; x < 5; x += 1) {
              const px = Math.min(
                canvas.width - 1,
                Math.max(
                  0,
                  Math.floor(
                    ((rect.left - box.left + (sampleWidth * (x + 0.5)) / 5) /
                      box.width) *
                      canvas.width,
                  ),
                ),
              );
              const py = Math.min(
                canvas.height - 1,
                Math.max(
                  0,
                  Math.floor(
                    ((rect.top - box.top + (rect.height * (y + 0.5)) / 3) /
                      box.height) *
                      canvas.height,
                  ),
                ),
              );
              if (pixels) {
                const offset = (py * canvas.width + px) * 4;
                samples.push([
                  pixels[offset],
                  pixels[offset + 1],
                  pixels[offset + 2],
                ]);
              } else {
                samples.push([base[0], base[1], base[2]]);
              }
            }
          }
        }
        for (const layer of backdropLayers)
          composite(samples, layer.color, layer.opacity);
        const parents = [];
        for (
          let parent = node;
          parent && parent !== app;
          parent = parent.parentElement
        ) {
          parents.push(parent);
        }
        let surfaceTransmittance = 1;
        for (let i = parents.length - 1; i >= 0; i -= 1) {
          const color = rgba(style(parents[i]).backgroundColor);
          if (color[3] > 0) {
            composite(samples, color);
            surfaceTransmittance *= 1 - color[3] / 255;
          }
        }
        const levels = samples.map(luminance).sort((a, b) => a - b);
        const { decision, mixed: rawMixed } = resolveInkDecision({
          levels,
          themeInk,
          previous: decisions.get(node),
          isHeading: node.tagName === "H1" || node.tagName === "H2",
          useHysteresis: Boolean(frame?.videoWidth) && !immediate,
          now,
        });
        const surfaceKind = surfaceTransmittance <= 0.32 ? "solid" : "translucent";
        const mixed = surfaceKind === "solid" ? false : rawMixed;
        decisions.set(node, decision);
        if (decision.pending && !settlingTimer) {
          settlingTimer = window.setTimeout(() => {
            settlingTimer = 0;
            update();
          }, 650);
        }
        const ink = decision.ink === "light" ? lightInk : darkInk;
        const mixedFlag = mixed ? "true" : "false";
        if (
          !node.dataset.adaptiveInk ||
          node.dataset.adaptivePolarity !== decision.ink ||
          node.dataset.adaptiveMixed !== mixedFlag ||
          node.dataset.adaptiveSurface !== surfaceKind ||
          node.style.getPropertyValue("--adaptive-ink") !== ink
        ) {
          toApply.push([node, ink, decision.ink, mixedFlag, surfaceKind]);
        }
      }
      // Phase 2: Batch all DOM writes after layout measurements complete.
      for (const node of toReset) {
        delete node.dataset.adaptiveInk;
        delete node.dataset.adaptivePolarity;
        delete node.dataset.adaptiveMixed;
        delete node.dataset.adaptiveSurface;
        node.style.removeProperty("--adaptive-ink");
        node.style.removeProperty("--adaptive-edge");
        decisions.delete(node);
      }
      for (const [node, ink, polarity, mixedFlag, surfaceKind] of toApply) {
        if (!node.dataset.adaptiveInk) node.dataset.adaptiveInk = "true";
        if (node.dataset.adaptivePolarity !== polarity)
          node.dataset.adaptivePolarity = polarity;
        if (node.dataset.adaptiveMixed !== mixedFlag)
          node.dataset.adaptiveMixed = mixedFlag;
        if (node.dataset.adaptiveSurface !== surfaceKind)
          node.dataset.adaptiveSurface = surfaceKind;
        node.style.setProperty("--adaptive-ink", ink);
      }
      for (const node of [...decisions.keys()]) {
        if (!node.isConnected) decisions.delete(node);
        else if (!seen.has(node) && node.closest("[data-fixed-ink]")) {
          delete node.dataset.adaptiveInk;
          delete node.dataset.adaptivePolarity;
          delete node.dataset.adaptiveMixed;
          delete node.dataset.adaptiveSurface;
          node.style.removeProperty("--adaptive-ink");
          node.style.removeProperty("--adaptive-edge");
          decisions.delete(node);
        }
      }
    };
    // Compute synchronously so the first painted frame already has the final ink.
    updateRef.current = update;
    update(true);
    const onImageReady = () => {
      cachedStatic.current.clear();
      update();
    };
    image?.addEventListener("load", onImageReady);
    image?.addEventListener("error", onImageReady);
    let queued = false;
    let queuedImmediate = false;
    const scheduleSync = (immediate = false) => {
      if (immediate === true) queuedImmediate = true;
      if (queued) return;
      queued = true;
      queueMicrotask(() => {
        const immediateRun = queuedImmediate;
        queuedImmediate = false;
        queued = false;
        update(immediateRun);
      });
    };
    let frameRequest = 0;
    let frameImmediate = false;
    let coalesceTimer = 0;
    const scheduleFrame = (immediate = false) => {
      if (immediate === true) frameImmediate = true;
      if (frameRequest) return;
      frameRequest = requestAnimationFrame(() => {
        const immediateRun = frameImmediate;
        frameImmediate = false;
        frameRequest = 0;
        update(immediateRun);
      });
    };
    const scheduleCoalesced = () => {
      if (coalesceTimer) return;
      coalesceTimer = window.setTimeout(() => {
        coalesceTimer = 0;
        scheduleFrame();
      }, 90);
    };
    const observer = new MutationObserver((records) => {
      const kind = classifyMutation(records);
      if (kind === "immediate") scheduleSync(true);
      else if (kind === "coalesced") scheduleCoalesced();
    });
    observer.observe(app, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ["class", "open", "aria-expanded"],
    });
    const onTransitionEnd = (event) => {
      if (isIgnorableNode(event.target)) return;
      if (
        event.propertyName === "transform" ||
        event.propertyName === "box-shadow" ||
        event.propertyName === "border-color"
      )
        return;
      scheduleCoalesced();
    };
    const onAnimationEnd = (event) => {
      if (isIgnorableNode(event.target)) return;
      if (event.animationName?.startsWith("kxl-")) return;
      scheduleCoalesced();
    };
    app.addEventListener("kynex-appearance-preview", scheduleSync);
    app.addEventListener("transitionend", onTransitionEnd);
    app.addEventListener("animationend", onAnimationEnd);
    const themeObserver = new MutationObserver(scheduleSync);
    themeObserver.observe(document.documentElement, {
      attributes: true,
      attributeFilter: ["data-theme"],
    });
    const onResize = () => {
      cachedStatic.current.clear();
      scheduleCoalesced();
    };
    window.addEventListener("resize", onResize, { passive: true });
    let scrollTimer = 0;
    const onScroll = () => {
      scheduleFrame(true);
      window.clearTimeout(scrollTimer);
      scrollTimer = window.setTimeout(() => scheduleFrame(true), 60);
    };
    const onScrollEnd = () => scheduleFrame(true);
    app.addEventListener("scroll", onScroll, { capture: true, passive: true });
    app.addEventListener("scrollend", onScrollEnd, { capture: true, passive: true });
    const video = activeBackdrop.querySelector(".wallpaper-video");
    const interval = video
      ? window.setInterval(() => {
          if (!video.paused) update();
        }, 1500)
      : 0;
    const onVideoFrame = () => scheduleFrame(false);
    video?.addEventListener("loadeddata", onVideoFrame);
    video?.addEventListener("seeked", onVideoFrame);
    return () => {
      live = false;
      if (updateRef.current === update) updateRef.current = null;
      image?.removeEventListener("load", onImageReady);
      image?.removeEventListener("error", onImageReady);
      window.clearTimeout(settlingTimer);
      window.clearTimeout(coalesceTimer);
      window.clearTimeout(warmScaleTimer);
      if (warmScaleIdle && window.cancelIdleCallback)
        window.cancelIdleCallback(warmScaleIdle);
      if (interval) window.clearInterval(interval);
      video?.removeEventListener("loadeddata", onVideoFrame);
      video?.removeEventListener("seeked", onVideoFrame);
      if (frameRequest) cancelAnimationFrame(frameRequest);
      window.clearTimeout(scrollTimer);
      observer.disconnect();
      themeObserver.disconnect();
      app.removeEventListener("kynex-appearance-preview", scheduleSync);
      app.removeEventListener("transitionend", onTransitionEnd);
      app.removeEventListener("animationend", onAnimationEnd);
      window.removeEventListener("resize", onResize);
      app.removeEventListener("scroll", onScroll, true);
      app.removeEventListener("scrollend", onScrollEnd, true);
    };
  }, [root, wallpaper, opacity, theme]);

  useLayoutEffect(() => {
    if (firstPageRun.current) {
      firstPageRun.current = false;
      return;
    }
    updateRef.current?.(true);
  }, [page]);
}

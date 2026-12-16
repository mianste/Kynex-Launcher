import { useContext, useLayoutEffect, useState } from "react";
import { GOOEY, QUICK } from "../liquid-glass/engine";
import { useGlassPopup } from "../liquid-glass/glass-popup";
import { MovingWallpaper } from "./LiquidGlass";

// The kit rewinds the entire item queue when closing. Reveal the rows together
// so a list of hundreds of versions takes the same time as a three-item menu.
GOOEY.itemsGap = 0;
QUICK.stretch.open = 2.5;
QUICK.stretch.close = 1.45;

export function useDropdown(open) {
  const live = useContext(MovingWallpaper);
  // Stretch keeps the button visible, even for a long scrollable list.
  const glass = useGlassPopup({ opening: "stretch", tempo: "quick", live });
  // Keep the surface for the exit animation, without exposing stale options.
  const [present, setPresent] = useState(false);
  const closing = !open && present;
  useLayoutEffect(() => {
    if (open) setPresent(true);
    else if (present) {
      if (matchMedia("(prefers-reduced-motion: reduce)").matches) {
        setPresent(false);
        return;
      }
      // The kit finishes glass-hold when the two surfaces rejoin. Bound the
      // wait in case the context or the anchor is lost during the return.
      const fallback = setTimeout(() => setPresent(false), 540);
      return () => clearTimeout(fallback);
    }
  }, [open, present]);
  return {
    glass,
    visible: open || closing,
    props: {
      popup: glass,
      "data-open": open ? "" : undefined,
      "data-ending-style": closing ? "" : undefined,
      "data-closing": closing || undefined,
      "aria-hidden": closing || undefined,
      inert: closing ? "" : undefined,
      onAnimationEnd(event) {
        if (closing && event.animationName === "glass-hold") setPresent(false);
      },
      onTransitionEnd(event) {
        if (
          closing &&
          event.currentTarget.hasAttribute("data-glass-off") &&
          event.propertyName === "opacity"
        )
          setPresent(false);
      },
    },
  };
}

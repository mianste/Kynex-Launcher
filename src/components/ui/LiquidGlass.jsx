import { createContext, useContext } from "react";
import {
  GlassPopupSurface,
  GlassPopupAnchor as PopupAnchor,
} from "../liquid-glass/glass-popup";
import { GlassLayer } from "../liquid-glass/glass-layer";

// Hidden splash content is absent from DOM snapshots. Register the lenses
// only after the backdrop is visible, without remounting their controls.
export const GlassSceneVisible = createContext(true);
export function GlassPopupAnchor(props) {
  return useContext(GlassSceneVisible) ? <PopupAnchor {...props} /> : null;
}

export const MovingWallpaper = createContext(false);
const controlOptics = {
  saturation: 1.5,
  bendMode: "bezel",
  refraction: -2.25,
  bendDepth: 0.65,
  rimShine: 0.65,
  clearBlur: 0,
  clearBlurEdge: 1,
  dispersion: 0.22,
  light: 0.65,
};

// Keep the launcher’s keyboard, IME and native form handlers on their hosts.
// Small controls only need to read their own track or the surrounding panel.
export function ControlGlass({ moving = false, ...props }) {
  const wallpaper = useContext(MovingWallpaper);
  const visible = useContext(GlassSceneVisible);
  if (!visible) return null;
  return (
    <GlassLayer
      material="clear"
      blur={0}
      tint={0.38}
      optics={controlOptics}
      pull={false}
      live={moving && wallpaper}
      except=".splash, .page-leaving, .choice-popover, .home-popover"
      {...props}
    />
  );
}

// Keep the glass still when the user scrolls a long list inside the menu.
export function GlassMenuSurface({
  popup,
  children,
  className,
  scrollProps,
  ...props
}) {
  const visible = useContext(GlassSceneVisible);
  return (
    <div
      data-fixed-ink=""
      data-glass-popup=""
      data-glass-off={visible ? undefined : ""}
      data-glass-skip=""
      className={className}
      {...props}
    >
      {visible && <GlassPopupSurface popup={popup} />}
      <div data-glass-list="" className="glass-menu-scroll" {...scrollProps}>
        {children}
      </div>
    </div>
  );
}

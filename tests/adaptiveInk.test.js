import { describe, expect, it } from "vitest";
import {
  chooseInk,
  compositeInkBackground,
  resolveInkDecision,
} from "../src/lib/adaptiveInk";
describe("adaptive ink stability", () => {
  it("includes the holiday scrim and its animated opacity before selecting text", () => {
    const sample = [[160, 120, 80]];
    compositeInkBackground(sample, [26, 17, 11, 128], 0);
    expect(sample).toEqual([[160, 120, 80]]);
    compositeInkBackground(sample, [26, 17, 11, 128], 1);
    const channels = sample[0]
      .map((value) => value / 255)
      .map((value) =>
        value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4,
      );
    const luminance = channels.reduce(
      (sum, value, i) => sum + value * [0.2126, 0.7152, 0.0722][i],
      0,
    );
    expect(
      chooseInk(
        undefined,
        1.05 / (luminance + 0.05),
        (luminance + 0.05) / 0.05,
        0,
      ).ink,
    ).toBe("light");
  });
  it("retains readable ink despite a brighter alternative", () => {
    const initial = chooseInk(undefined, 5, 4, 0);
    expect(chooseInk(initial, 4.6, 8, 3000).ink).toBe("light");
  });
  it("ignores alternating frames and changes after sustained poor contrast", () => {
    let state = chooseInk(undefined, 10, 2, 0);
    for (let time = 2000; time < 5000; time += 200) {
      state = chooseInk(state, 2, 10, time);
      state = chooseInk(state, 10, 2, time + 100);
      expect(state.ink).toBe("light");
    }
    state = chooseInk(state, 2, 10, 5000);
    expect(chooseInk(state, 2, 10, 5599).ink).toBe("light");
    state = chooseInk(state, 2, 10, 5600);
    expect(state.ink).toBe("dark");
    state = chooseInk(state, 10, 2, 5700);
    expect(chooseInk(state, 10, 2, 6500).ink).toBe("dark");
    expect(chooseInk(state, 10, 2, 7400).ink).toBe("light");
  });
  it("keeps split light/dark headings anchored to theme ink even on video wallpapers", () => {
    const eightDarkSevenLight = [
      ...Array(8).fill(0.04),
      ...Array(7).fill(0.48),
    ];
    const sevenDarkEightLight = [
      ...Array(7).fill(0.04),
      ...Array(8).fill(0.48),
    ];
    const first = resolveInkDecision({
      levels: eightDarkSevenLight,
      themeInk: "light",
      isHeading: true,
      useHysteresis: true,
      now: 0,
    });
    expect(first.mixed).toBe(true);
    expect(first.decision.ink).toBe("light");

    const shifted = resolveInkDecision({
      levels: sevenDarkEightLight,
      themeInk: "light",
      previous: first.decision,
      isHeading: true,
      useHysteresis: true,
      now: 3000,
    });
    expect(shifted.mixed).toBe(true);
    expect(shifted.decision.ink).toBe("light");
  });
  it("still flips when a backdrop becomes overwhelmingly bright or dark", () => {
    const uniformBright = Array(15).fill(0.75);
    const brightDecision = resolveInkDecision({
      levels: uniformBright,
      themeInk: "light",
      isHeading: true,
      useHysteresis: false,
      now: 0,
    });
    expect(brightDecision.decision.ink).toBe("dark");

    const uniformDark = Array(15).fill(0.04);
    const darkDecision = resolveInkDecision({
      levels: uniformDark,
      themeInk: "dark",
      isHeading: true,
      useHysteresis: false,
      now: 0,
    });
    expect(darkDecision.decision.ink).toBe("light");
  });
  it("respects video hysteresis when returning to theme ink after an opposite-ink switch", () => {
    const prevDark = { ink: "dark", changedAt: 2000 };
    const split = [...Array(7).fill(0.04), ...Array(8).fill(0.48)];
    const immediate = resolveInkDecision({
      levels: split,
      themeInk: "light",
      previous: prevDark,
      isHeading: true,
      useHysteresis: true,
      now: 2200,
    });
    expect(immediate.decision.ink).toBe("dark");
    expect(immediate.decision.pending).toBe("light");

    const settled = resolveInkDecision({
      levels: split,
      themeInk: "light",
      previous: immediate.decision,
      isHeading: true,
      useHysteresis: true,
      now: 3900,
    });
    expect(settled.decision.ink).toBe("light");
  });
});

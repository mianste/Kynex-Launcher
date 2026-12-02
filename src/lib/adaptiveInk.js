// Keep readable ink stable. A moving background must stay on the other side
// of the threshold before a colour change is accepted.
export function compositeInkBackground(samples, color, opacity = 1) {
  const alpha = (color[3] / 255) * opacity;
  if (!alpha) return;
  for (const rgb of samples)
    for (let channel = 0; channel < 3; channel++)
      rgb[channel] = color[channel] * alpha + rgb[channel] * (1 - alpha);
}

export function chooseInk(previous, white, black, now) {
  const best = white > black ? "light" : "dark";
  if (!previous) return { ink: best, changedAt: now };
  const currentScore = previous.ink === "light" ? white : black;
  const otherScore = previous.ink === "light" ? black : white;
  if (
    best === previous.ink ||
    currentScore >= 4.5 ||
    otherScore < currentScore * 1.5
  ) {
    return { ink: previous.ink, changedAt: previous.changedAt };
  }
  if (previous.pending !== best)
    return { ...previous, pending: best, pendingAt: now };
  if (now - previous.pendingAt >= 600 && now - previous.changedAt >= 1800) {
    return { ink: best, changedAt: now };
  }
  return previous;
}

/**
 * Resolve stable adaptive ink polarity from sorted luminance samples [0..1].
 *
 * Uses mean luminance instead of a bimodal median so text straddling a sharp
 * light/dark wallpaper boundary never flips when the background shifts slightly
 * or plays a dynamic video. Mixed high-contrast boundaries stay on the active
 * theme ink (backed by optical contrast shadows) unless the backdrop becomes
 * overwhelmingly opposite-toned.
 */
export function resolveInkDecision({
  levels,
  themeInk,
  previous,
  isHeading = false,
  useHysteresis = false,
  now = 0,
}) {
  const lowLum = levels[Math.floor((levels.length - 1) * 0.1)];
  const highLum = levels[Math.floor((levels.length - 1) * 0.9)];
  let sum = 0;
  for (let i = 0; i < levels.length; i += 1) sum += levels[i];
  const meanLum = sum / levels.length;
  const whiteScore = 1.05 / (highLum + 0.05);
  const blackScore = (lowLum + 0.05) / 0.05;
  const whiteMean = 1.05 / (meanLum + 0.05);
  const blackMean = (meanLum + 0.05) / 0.05;
  const spread = highLum - lowLum;
  const mixed = spread > 0.22 || Math.max(whiteScore, blackScore) < 4.5;
  const themeWorst = themeInk === "light" ? whiteScore : blackScore;
  const themeMean = themeInk === "light" ? whiteMean : blackMean;
  const keepThemeInk =
    spread > 0.22
      ? themeMean >= (isHeading ? 2.0 : 2.4)
      : isHeading
        ? themeWorst >= 3 || themeMean >= 4.2
        : themeMean >= 5.2 && themeWorst >= 2.8;
  let decision;
  if (keepThemeInk) {
    if (!useHysteresis || !previous || previous.ink === themeInk) {
      decision = {
        ink: themeInk,
        changedAt: previous?.ink === themeInk ? previous.changedAt : now,
      };
    } else {
      decision = chooseInk(
        previous,
        themeInk === "light" ? 10 : 1,
        themeInk === "dark" ? 10 : 1,
        now,
      );
    }
  } else {
    decision = chooseInk(
      useHysteresis ? previous : undefined,
      mixed ? whiteMean : whiteScore,
      mixed ? blackMean : blackScore,
      now,
    );
  }
  return { decision, mixed };
}

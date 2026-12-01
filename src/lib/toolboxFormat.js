export function formatBytes(bytes) {
  if (typeof bytes !== "number" || !Number.isFinite(bytes) || bytes < 0) {
    return "未知大小";
  }
  if (bytes === 0) return "0 B";
  const units = ["B", "KB", "MB", "GB", "TB"];
  let value = bytes;
  let index = 0;
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024;
    index += 1;
  }
  const digits = index === 0 ? 0 : value >= 100 ? 0 : index >= 2 ? 1 : 1;
  return `${value.toFixed(digits)} ${units[index]}`;
}

export function formatSpeed(bytesPerSec) {
  if (
    typeof bytesPerSec !== "number" ||
    !Number.isFinite(bytesPerSec) ||
    bytesPerSec <= 0
  ) {
    return "0 KB/s";
  }
  return `${formatBytes(bytesPerSec)}/s`;
}

export function formatEta(seconds) {
  if (
    typeof seconds !== "number" ||
    !Number.isFinite(seconds) ||
    seconds < 0
  ) {
    return "计算中…";
  }
  if (seconds === 0) return "即将完成";
  if (seconds < 60) return `剩余 ${Math.ceil(seconds)} 秒`;
  const minutes = Math.floor(seconds / 60);
  const secs = Math.floor(seconds % 60);
  if (minutes < 60) {
    return secs > 0 ? `剩余 ${minutes} 分 ${secs} 秒` : `剩余 ${minutes} 分`;
  }
  const hours = Math.floor(minutes / 60);
  const remMinutes = minutes % 60;
  return remMinutes > 0
    ? `剩余 ${hours} 小时 ${remMinutes} 分`
    : `剩余 ${hours} 小时`;
}

export function memoryTone(loadPercent) {
  if (loadPercent >= 85) return "bad";
  if (loadPercent >= 70) return "warn";
  return "ok";
}

export function clampDownloadThreads(value, fallback = 16) {
  const num = Number(value);
  if (!Number.isFinite(num) || num <= 0) return fallback;
  return Math.min(64, Math.max(1, Math.round(num)));
}

export function validateDownloadUrl(raw) {
  const text = String(raw ?? "").trim();
  if (!text) return "请先粘贴下载链接";
  try {
    const parsed = new URL(text);
    if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
      return "只能用 http 或 https 开头的下载链接";
    }
    if (!parsed.hostname) return "这条链接不完整，请重新复制再试";
    return "";
  } catch {
    return "这条链接格式不对，请检查一下再试";
  }
}

export function downloadProgressPercent(task) {
  if (!task) return 0;
  if (task.status === "completed") return 100;
  if (!task.totalBytes || task.totalBytes <= 0) return 0;
  return Math.min(
    100,
    Math.max(0, Math.round((task.downloadedBytes / task.totalBytes) * 100)),
  );
}

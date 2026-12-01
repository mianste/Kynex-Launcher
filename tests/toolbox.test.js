import { describe, it, expect } from "vitest";
import {
  clampDownloadThreads,
  downloadProgressPercent,
  formatBytes,
  formatEta,
  formatSpeed,
  memoryTone,
  validateDownloadUrl,
} from "../src/lib/toolboxFormat";

describe("toolbox formatting and validation", () => {
  it("formats byte sizes and speeds cleanly", () => {
    expect(formatBytes(-1)).toBe("未知大小");
    expect(formatBytes(0)).toBe("0 B");
    expect(formatBytes(512)).toBe("512 B");
    expect(formatBytes(1024 * 1024 * 12.5)).toBe("12.5 MB");
    expect(formatBytes(1024 * 1024 * 1024 * 8)).toBe("8.0 GB");
    expect(formatSpeed(0)).toBe("0 KB/s");
    expect(formatSpeed(1024 * 1024 * 25.4)).toBe("25.4 MB/s");
  });

  it("formats ETA values in plain Chinese", () => {
    expect(formatEta(-1)).toBe("计算中…");
    expect(formatEta(0)).toBe("即将完成");
    expect(formatEta(18)).toBe("剩余 18 秒");
    expect(formatEta(125)).toBe("剩余 2 分 5 秒");
    expect(formatEta(3660)).toBe("剩余 1 小时 1 分");
  });

  it("validates HTTP/HTTPS URLs and clamps thread counts", () => {
    expect(validateDownloadUrl("")).not.toBe("");
    expect(validateDownloadUrl("ftp://example.com/a.zip")).not.toBe("");
    expect(validateDownloadUrl("not a url")).not.toBe("");
    expect(validateDownloadUrl("https://example.com/file.zip")).toBe("");
    expect(validateDownloadUrl("http://127.0.0.1:8080/test.bin")).toBe("");

    expect(clampDownloadThreads(64)).toBe(64);
    expect(clampDownloadThreads(128)).toBe(64);
    expect(clampDownloadThreads(0, 16)).toBe(16);
    expect(clampDownloadThreads(8)).toBe(8);
  });

  it("computes memory tones and task progress percentages", () => {
    expect(memoryTone(50)).toBe("ok");
    expect(memoryTone(75)).toBe("warn");
    expect(memoryTone(90)).toBe("bad");

    expect(
      downloadProgressPercent({
        status: "downloading",
        downloadedBytes: 250,
        totalBytes: 1000,
      }),
    ).toBe(25);
    expect(
      downloadProgressPercent({
        status: "completed",
        downloadedBytes: 500,
        totalBytes: -1,
      }),
    ).toBe(100);
  });
});

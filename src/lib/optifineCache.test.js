import { beforeEach, describe, expect, it, vi } from "vitest";

const apiMock = vi.fn();

vi.mock("./bridge", () => ({
  desktop: true,
  api: (...args) => apiMock(...args),
}));

import {
  getOptiFineVersions,
  peekOptiFineVersions,
  resetOptiFineCache,
  warmOptiFineIndex,
} from "./optifineCache";

describe("optifineCache", () => {
  beforeEach(() => {
    apiMock.mockReset();
    resetOptiFineCache();
  });

  it("preloads all OptiFine versions at startup and answers synchronously afterwards", async () => {
    apiMock.mockResolvedValueOnce({
      "1.20.1": [{ value: "HD_U_I6", filename: "OptiFine_1.20.1_HD_U_I6.jar", edition: "HD_U", patch: "I6" }],
    });

    expect(peekOptiFineVersions("1.20.1")).toBeNull();
    await warmOptiFineIndex();

    expect(apiMock).toHaveBeenCalledTimes(1);
    expect(apiMock).toHaveBeenCalledWith("optifine_index", { force: false });
    expect(peekOptiFineVersions("1.20.1")).toHaveLength(1);
    expect(peekOptiFineVersions("1.21.5")).toEqual([]);

    const rows = await getOptiFineVersions("1.20.1");
    expect(rows[0].value).toBe("HD_U_I6");
    expect(apiMock).toHaveBeenCalledTimes(1);
  });

  it("deduplicates concurrent warmup requests and supports forced refresh", async () => {
    let resolveFirst;
    apiMock.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveFirst = resolve;
        }),
    );

    const p1 = warmOptiFineIndex();
    const p2 = getOptiFineVersions("1.21.4");
    expect(apiMock).toHaveBeenCalledTimes(1);

    resolveFirst({
      "1.21.4": [{ value: "HD_U_J3", filename: "OptiFine_1.21.4_HD_U_J3.jar", edition: "HD_U", patch: "J3" }],
    });
    const [, rows] = await Promise.all([p1, p2]);
    expect(rows[0].value).toBe("HD_U_J3");

    apiMock.mockResolvedValueOnce({
      "1.21.4": [{ value: "HD_U_J4", filename: "OptiFine_1.21.4_HD_U_J4.jar", edition: "HD_U", patch: "J4" }],
    });
    const refreshed = await getOptiFineVersions("1.21.4", true);
    expect(refreshed[0].value).toBe("HD_U_J4");
    expect(apiMock).toHaveBeenCalledWith("optifine_index", { force: true });
  });
});

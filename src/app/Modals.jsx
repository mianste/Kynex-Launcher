import { ChoiceSelect } from "../components/ui/ChoiceSelect";
import { useEffect, useState } from "react";
import {
  Check,
  Copy,
  FolderOpen,
  Globe,
  Settings,
  ShieldCheck,
  Settings2,
} from "lucide-react";
import {
  Button,
  Field,
  Input,
  MemorySlider,
  Switch,
  Modal,
  OptionSelect,
  Tabs,
  SearchInput,
  Badge,
  Empty,
} from "../components/ui";
import { useStore, guarded, launch, launchPreparing } from "../store";
import { api, desktop, external, pickFile } from "../lib/bridge";
import {
  getOptiFineVersions,
  peekOptiFineVersions,
} from "../lib/optifineCache";
import { parseInstallTarget } from "../lib/installTarget";
import { requestGuideSection } from "../lib/guideNavigation";
import { ExportPack } from "../features/library/ExportPack";
import { useMicrosoftLogin } from "../features/account/useMicrosoftLogin";
import { MotionPresence } from "../components/ui/Motion";
import {
  LoaderIcon,
  loaderLabels,
  InstanceIcon,
} from "../components/ui/LoaderIcon";
const loaderNames = [
  "vanilla",
  "fabric",
  "quilt",
  "forge",
  "neoforge",
  "optifine",
];
export function Modals() {
  const s = useStore();
  const modal = s.modal;
  return (
    <MotionPresence>
      {modal ? (
        <ModalContent
          key={`${modal.kind}-${modal.data}`}
          kind={modal.kind}
          data={modal.data}
        />
      ) : null}
    </MotionPresence>
  );
}
function ModalContent({ kind, data }) {
  switch (kind) {
    case "versions":
      return <Versions />;
    case "install": {
      // 下载页可以直接把「游戏版本|加载器」带进安装窗口，省去再选一次。
      const { version, preset } = parseInstallTarget(data);
      return <Install version={version} preset={preset} />;
    }
    case "login":
      return <Login />;
    case "instance-settings":
      return <VersionSettings id={data} />;
    case "pack":
      return <Pack path={data ?? ""} />;
    case "export":
      return <ExportPack id={data} />;
    case "remove-account":
      return <RemoveAccount id={data ?? ""} />;
    case "remove-instance":
      return <RemoveInstance id={data ?? ""} />;
    default:
      return null;
  }
}
function Versions() {
  const s = useStore();
  const [q, Q] = useState("");
  const [selected, S] = useState(s.selected);
  useEffect(() => {
    if (desktop) void useStore.getState().refresh().catch(() => {});
  }, []);
  const shown = s.instances.filter((i) => i.name.toLowerCase().includes(q.trim().toLowerCase()));
  return (
    <Modal
      title="选择版本"
      footer={
        <>
          <Button onClick={s.hide}>取消</Button>
          <Button
            primary
            disabled={!s.instances.some((i) => i.id === selected)}
            onClick={() => {
              useStore.setState({ selected });
              s.hide();
            }}
          >
            使用此版本
          </Button>
        </>
      }
    >
      <SearchInput value={q} onChange={Q} placeholder="搜索实例名称" />
      <div className="version-options">
        {shown.map((i) => (
          <div className={`version-option${i.id === selected ? " on" : ""}`} key={i.id}>
            <button
              className="version-option-select"
              aria-pressed={i.id === selected}
              onClick={() => S(i.id)}
            >
              <InstanceIcon instance={i} className="instance-picker-icon" />
              <div className="grow">
                <b>{i.name}</b>
                <small className="mono">
                  {i.version} · {loaderLabels[i.loader] ?? i.loader}
                </small>
              </div>
              {i.id === selected && <Check size={18} />}
            </button>
            <Button
              className="version-option-settings"
              title="打开版本管理"
              aria-label={`${i.name} 版本管理`}
              onClick={() => {
                useStore.setState({ selected: i.id });
                s.setPage("instance");
                requestGuideSection("instance", "概览");
                s.hide();
              }}
            >
              <Settings size={16} />
            </Button>
          </div>
        ))}
        {!!s.instances.length && !shown.length && <Empty title="没有匹配的版本" />}
        {!s.instances.length && (
          <Empty title="先安装一个版本">
            <Button
              onClick={() => {
                s.hide();
                s.setPage("discover");
              }}
            >
              去下载
            </Button>
          </Empty>
        )}
      </div>
    </Modal>
  );
}
function Install({ version, preset }) {
  const s = useStore();
  const [loader, L] = useState(preset ?? "vanilla");
  const [versions, V] = useState([]);
  const [lv, LV] = useState("");
  const [name, N] = useState(`${version}-Vanilla`);
  const [error, E] = useState("");
  const [loading, B] = useState(false);
  const [installing, I] = useState(false);
  const [loaderVersions, LoaderVersions] = useState({});
  const [loaderRetry, LoaderRetry] = useState(0);
  const [optifine, setOptifine] = useState(
    () => peekOptiFineVersions(version) ?? [],
  );
  const [optifineLoading, setOptifineLoading] = useState(
    () => desktop && peekOptiFineVersions(version) === null,
  );
  const [optifineError, setOptifineError] = useState("");
  const [addon, setAddon] = useState("");
  useEffect(() => {
    L(preset ?? "vanilla");
    LoaderVersions({});
  }, [version, preset]);
  useEffect(() => {
    let active = true;
    if (desktop)
      for (const kind of ["fabric", "quilt", "forge", "neoforge"]) {
        void api("loaders", {
          game: version,
          loader: kind,
          force: loaderRetry > 0,
        })
          .then((rows) => {
            if (active)
              LoaderVersions((before) => ({
                ...before,
                [kind]: Array.isArray(rows)
                  ? { rows }
                  : { error: "版本列表无效" },
              }));
          })
          .catch(() => {
            if (active)
              LoaderVersions((before) => ({
                ...before,
                [kind]: { error: "暂时无法查询" },
              }));
          });
      }
    return () => {
      active = false;
    };
  }, [version, loaderRetry]);
  useEffect(() => {
    let active = true;
    setAddon("");
    setOptifineError("");
    if (!desktop) {
      setOptifine([]);
      setOptifineLoading(false);
      return;
    }
    const force = loaderRetry > 0;
    const cached = force ? null : peekOptiFineVersions(version);
    if (cached !== null) {
      setOptifine(cached);
      setOptifineLoading(false);
      return;
    }
    setOptifine([]);
    setOptifineLoading(true);
    getOptiFineVersions(version, force)
      .then((rows) => {
        if (active) setOptifine(Array.isArray(rows) ? rows : []);
      })
      .catch((error) => {
        if (active) setOptifineError(String(error));
      })
      .finally(() => {
        if (active) setOptifineLoading(false);
      });
    return () => {
      active = false;
    };
  }, [version, loaderRetry]);
  useEffect(() => {
    N(
      `${version}-${loader === "vanilla" ? "Vanilla" : loader[0].toUpperCase() + loader.slice(1)}`,
    );
    V([]);
    LV("");
    E("");
    setAddon("");
  }, [loader, version]);
  useEffect(() => {
    E("");
    B(false);
    if (loader === "vanilla" || loader === "optifine" || !desktop) return;
    const result = loaderVersions[loader];
    B(!result);
    V(result?.rows ?? []);
    LV((before) =>
      result?.rows?.includes(before) ? before : (result?.rows?.[0] ?? ""),
    );
    if (result?.error) E("暂时无法查询此加载器的版本，请重新检测。");
  }, [loader, version, loaderVersions[loader]]);
  useEffect(() => {
    if (loader === "optifine") LV(optifine[0]?.value ?? "");
  }, [loader, optifine]);
  const compatibleOptifine = optifine.filter(
    (row) => row.forge && versions.includes(row.forge),
  );
  const addonRelease = optifine.find((row) => row.value === addon);
  const invalidAddon = !!addon && addonRelease?.forge !== lv;
  async function install(onlyVanilla = false) {
    I(true);
    s.hide();
    const installed = await api("install", {
      version,
      loader: onlyVanilla ? "vanilla" : loader,
      loaderVersion: lv,
      optifineVersion: onlyVanilla ? "" : addon,
      name,
      settings: s.settings,
    });
    if (installed?.id) {
      if (installed.componentNotice) s.notify(installed.componentNotice);
      useStore.setState((state) => ({
        instances: state.instances.some((item) => item.id === installed.id)
          ? state.instances
          : [...state.instances, installed],
        selected: state.selected || installed.id,
      }));
    }
    await useStore.getState().refresh().catch(() => {});
  }
  return (
    <Modal
      title={`安装 Minecraft ${version}`}
      wide
      footer={
        <>
          <Button disabled={installing} onClick={s.hide}>
            取消
          </Button>
          <Button
            busy={installing}
            onClick={() => guarded(() => install(true))}
          >
            仅安装原版
          </Button>
          <Button
            primary
            busy={installing}
            disabled={
              loading ||
              (loader !== "vanilla" && !lv) ||
              (loader === "optifine" && optifineLoading) ||
              invalidAddon
            }
            onClick={() => guarded(() => install())}
          >
            开始安装
          </Button>
        </>
      }
    >
      <p className="muted">选择基础加载器；Forge 可追加兼容的 OptiFine。</p>
      <div className="loader-grid">
        {loaderNames.map((l) => (
          <button
            key={l}
            title={loaderLabels[l]}
            aria-label={loaderLabels[l]}
            disabled={
              installing ||
              (l !== "vanilla" &&
                (l === "optifine"
                  ? optifineLoading || !optifine.length
                  : !loaderVersions[l]?.rows?.length))
            }
            onClick={() => L(l)}
            className={loader === l ? "on" : ""}
          >
            <LoaderIcon loader={l} />
            <span className="loader-name">
              {
                {
                  vanilla: "原版",
                  fabric: "Fabric",
                  quilt: "Quilt",
                  forge: "Forge",
                  neoforge: "NeoForge",
                  optifine: "OptiFine",
                }[l]
              }
            </span>
            {l !== "vanilla" && (
              <small className="loader-availability">
                {l === "optifine"
                  ? optifineLoading
                    ? "查询中…"
                    : optifineError
                      ? "查询失败"
                      : optifine.length
                        ? "可用"
                        : "无兼容版本"
                  : loaderVersions[l]?.error
                    ? "查询失败"
                    : !loaderVersions[l]
                      ? "查询中…"
                      : loaderVersions[l]?.rows?.length
                        ? "可用"
                        : "无兼容版本"}
              </small>
            )}
            {loader === l && <Check size={14} />}
          </button>
        ))}
      </div>
      {(Object.values(loaderVersions).some((value) => value?.error) ||
        optifineError) && (
        <div className="loader-query-retry">
          <span>部分加载器查询失败，原版安装仍可使用。</span>
          <Button onClick={() => LoaderRetry((n) => n + 1)}>重新检测</Button>
        </div>
      )}
      {loader === "optifine" ? (
        <Field
          label="OptiFine 版本"
          hint={
            optifineLoading
              ? "正在读取版本…"
              : optifine.length
                ? "直接下载并安装到此实例。"
                : "所选 Minecraft 版本暂无可用的 OptiFine。"
          }
        >
          <OptionSelect
            label="OptiFine 版本"
            value={lv}
            onChange={LV}
            disabled={optifineLoading || !optifine.length}
            options={optifine.map((row) => ({
              value: row.value,
              label: row.value,
              hint: row.patch.includes("pre") ? "预览版" : "正式版",
            }))}
          />
        </Field>
      ) : (
        loader !== "vanilla" && (
          <Field
            label="加载器版本"
            hint={
              loading
                ? "正在查询兼容版本…"
                : loader === "fabric"
                  ? "有兼容版本时，将自动安装 Fabric API 及其必需前置。"
                  : loader === "quilt"
                    ? "有兼容版本时，将自动安装 QFAPI / QSL 及其必需前置。"
                    : "仅列出所选游戏版本的兼容结果。"
            }
          >
            <div className="loader-version">
              <OptionSelect
                label="加载器版本"
                className="drop-up"
                value={lv}
                onChange={LV}
                options={versions.map((value) => ({
                  value,
                  label: value,
                }))}
              />
              <small>
                {loading ? "正在读取版本…" : `${versions.length} 个兼容版本`}
              </small>
            </div>
          </Field>
        )
      )}
      {loader === "forge" && (
        <section className="install-addon">
          <div className="install-addon-heading">
            <LoaderIcon loader="optifine" />
            <div className="grow">
              <b>同时安装 OptiFine</b>
              <small>
                {optifineLoading
                  ? "正在查询兼容版本…"
                  : compatibleOptifine.length
                    ? "选择后自动匹配对应 Forge，直接在启动器内安装。"
                    : "此游戏版本暂无已声明兼容的 Forge + OptiFine 组合。"}
              </small>
            </div>
            <Switch
              label="同时安装 OptiFine"
              on={!!addon}
              disabled={!compatibleOptifine.length}
              change={(next) => {
                const row =
                  compatibleOptifine.find((row) => row.forge === lv) ??
                  compatibleOptifine[0];
                if (!next) {
                  setAddon("");
                } else if (row) {
                  setAddon(row.value);
                  LV(row.forge);
                }
              }}
            />
          </div>
          {!!addon && (
            <Field
              label="OptiFine 版本"
              hint={
                invalidAddon
                  ? `需要 Forge ${addonRelease?.forge}，请重新选择兼容的组合。`
                  : `匹配 Forge ${addonRelease?.forge}`
              }
            >
              <OptionSelect
                label="OptiFine 附加版本"
                value={addon}
                onChange={(value) => {
                  const row = compatibleOptifine.find(
                    (row) => row.value === value,
                  );
                  if (row) {
                    setAddon(value);
                    LV(row.forge);
                  }
                }}
                options={compatibleOptifine.map((row) => ({
                  value: row.value,
                  label: row.value,
                  hint: `Forge ${row.forge}`,
                }))}
              />
            </Field>
          )}
        </section>
      )}
      {(loader === "optifine" || loader === "forge") && optifineError && (
        <div className="notice error">{optifineError}</div>
      )}
      {error && <div className="notice error">{error}</div>}
      <Field label="实例名称">
        <Input
          value={name}
          maxLength={80}
          onChange={(e) => N(e.target.value)}
        />
      </Field>
      {!desktop && (
        <div className="notice">网页仅预览界面。实际安装请运行桌面版。</div>
      )}
      {installing && (
        <div className="notice">
          正在安装，可在窗口底部查看进度。
          <Button onClick={() => guarded(() => api("cancel"))}>取消任务</Button>
        </div>
      )}
    </Modal>
  );
}
export function SettingsFields({ value, change, allowCustom = false }) {
  const set = (v) => change({ ...value, ...v });
  return (
    <div className="form-grid">
      <Field label="内存分配">
        <MemorySlider
          value={value.memory}
          onChange={(memory) => set({ memory })}
        />
      </Field>
      <Field label="Java 可执行文件" hint="留空自动匹配">
        <Input
          value={value.java}
          placeholder="java / java.exe 路径"
          onChange={(e) => set({ java: e.target.value })}
        />
      </Field>
      <Field label="窗口宽度">
        <Input
          type="number"
          min={640}
          max={7680}
          value={value.width}
          onChange={(e) => set({ width: Number(e.target.value) })}
        />
      </Field>
      <Field label="窗口高度">
        <Input
          type="number"
          min={360}
          max={4320}
          value={value.height}
          onChange={(e) => set({ height: Number(e.target.value) })}
        />
      </Field>
      <Field label="版本隔离">
        <ChoiceSelect
          aria-label="版本隔离"
          className="input"
          value={value.isolation}
          onValueChange={(selectedValue) => set({ isolation: selectedValue })}
        >
          <option value="all">全部独立</option>
          <option value="modded">仅模组实例独立</option>
          <option value="shared">共享目录</option>
          {allowCustom && <option value="custom">自定义运行目录</option>}
        </ChoiceSelect>
      </Field>
      {allowCustom && value.isolation === "custom" && (
        <Field label="运行目录">
          <div className="actions">
            <Input
              aria-label="版本运行目录"
              value={value.gameDirectory || ""}
              placeholder="存档、模组和配置所在的文件夹"
              onChange={(e) => set({ gameDirectory: e.target.value })}
            />
            <Button
              onClick={() =>
                void guarded(async () => {
                  const path = await pickFile([], true);
                  if (path) set({ gameDirectory: path });
                })
              }
            >
              浏览…
            </Button>
          </div>
        </Field>
      )}
    </div>
  );
}
function VersionSettings({ id }) {
  const s = useStore();
  const instance = s.instances.find((i) => i.id === (id || s.selected));
  const [value, V] = useState(instance?.settings ?? s.settings);
  const [busy, B] = useState(false);
  const settingsChanged =
    JSON.stringify(value) !== JSON.stringify(instance?.settings);
  return (
    <Modal
      title={`版本设置 · ${instance?.name ?? "未选择实例"}`}
      footer={
        <>
          <Button
            disabled={!instance || busy || settingsChanged}
            title={settingsChanged ? "请先保存版本设置" : undefined}
            onClick={() => {
              if (!instance) return;
              useStore.setState({ selected: instance.id });
              s.setPage("instance");
              requestGuideSection("instance", "投影");
              s.hide();
            }}
          >
            <FolderOpen size={15} /> 投影文件管理
          </Button>
          <Button onClick={s.hide}>取消</Button>
          <Button
            primary
            busy={busy}
            disabled={!instance}
            onClick={() =>
              guarded(async () => {
                if (!instance) return;
                B(true);
                try {
                  await api("save_instance", {
                    id: instance.id,
                    settings: value,
                  });
                  await s.refresh();
                  s.hide();
                  s.notify("实例设置已保存");
                } finally {
                  B(false);
                }
              })
            }
          >
            保存
          </Button>
        </>
      }
    >
      <SettingsFields value={value} change={V} allowCustom />
    </Modal>
  );
}
function Login() {
  const s = useStore();
  const [tab, T] = useState("微软正版");
  const [name, N] = useState("");
  const [email, EM] = useState("");
  const [password, PW] = useState("");
  const [server, SV] = useState("https://littleskin.cn/api/yggdrasil");
  const microsoft = useMicrosoftLogin();
  const [busy, B] = useState(false);
  const [error, E] = useState("");
  const [profiles, PR] = useState([]);
  const [profile, PF] = useState("");
  const validOfflineName = /^[A-Za-z0-9_]{3,16}$/.test(name);
  const [authMeta, AuthMeta] = useState(null);
  const [checking, Checking] = useState(false);
  const [clientId, ClientId] = useState(s.settings.clientId);
  const [configOpen, ConfigOpen] = useState(false);
  const [msConfigured, MsConfigured] = useState(false);
  const [msEmbedded, MsEmbedded] = useState(false);
  useEffect(() => {
    if (!desktop) return;
    let live = true;
    api("microsoft_status", {
      clientId: s.settings.clientId,
    })
      .then((value) => {
        if (live) {
          MsConfigured(value.configured);
          MsEmbedded(Boolean(value.embedded));
        }
      })
      .catch(() => {});
    return () => {
      live = false;
    };
  }, [s.settings.clientId]);
  useEffect(() => {
    if (/Client ID|配置/.test(microsoft.error)) ConfigOpen(true);
  }, [microsoft.error]);
  function cleanServer() {
    const raw = server
      .trim()
      .replace(/^authlib-injector:yggdrasil-server:/i, "");
    const value = raw.startsWith("https%3A") ? decodeURIComponent(raw) : raw;
    const u = new URL(value);
    if (u.protocol !== "https:") throw new Error("认证服务器需要 HTTPS 地址");
    return u.toString().replace(/\/$/, "");
  }
  async function checkServer() {
    Checking(true);
    try {
      const url = cleanServer();
      const meta = await api("auth_server", { server: url });
      AuthMeta(meta);
      SV(url);
      return url;
    } finally {
      Checking(false);
    }
  }
  async function doLogin() {
    B(true);
    E("");
    try {
      let added;
      if (tab === "离线") {
        added = await api("offline_login", { name });
      } else if (tab === "外置认证") {
        const checkedServer = await checkServer();
        const v = await api("external_login", {
          server: checkedServer,
          email,
          password,
          profile: profile || null,
        });
        if ("profiles" in v) {
          PR(v.profiles);
          PF(v.profiles[0]?.id ?? "");
          return;
        }
        added = v;
      }
      await s.refresh();
      if (added) useStore.setState({ accountId: added.id });
      s.hide();
      s.notify("账号已添加");
      PW("");
    } catch (e) {
      E(String(e));
    } finally {
      B(false);
    }
  }
  return (
    <Modal
      title="添加账号"
      footer={
        <>
          <Button
            disabled={busy}
            onClick={() => {
              microsoft.cancel();
              s.hide();
            }}
          >
            取消
          </Button>
          <Button
            primary
            busy={busy || microsoft.busy}
            disabled={tab === "离线" && !validOfflineName}
            onClick={() =>
              tab === "微软正版" ? void microsoft.start() : void doLogin()
            }
          >
            {tab === "微软正版"
              ? microsoft.busy
                ? "正在等待网页授权…"
                : "微软账号登录"
              : tab === "离线"
                ? "创建账号"
                : "登录"}
          </Button>
        </>
      }
    >
      <Tabs
        items={["微软正版", "离线", "外置认证"]}
        value={tab}
        onChange={(t) => {
          microsoft.cancel();
          T(t);
          E("");
          PW("");
        }}
      />
      {tab === "微软正版" ? (
        <div className="microsoft-login">
          <div className="microsoft-login-icon" aria-hidden="true">
            <i />
            <i />
            <i />
            <i />
          </div>
          <h3>使用微软账号登录 Minecraft</h3>
          <p>在微软官方网站完成登录，KXL 将自动读取你的 Java 版游戏档案。</p>
          <div className="microsoft-login-steps">
            <span>1　自动复制设备码</span>
            <span>2　在微软网页粘贴授权</span>
            <span>3　自动完成登录</span>
          </div>
          {microsoft.flow && (
            <div className="microsoft-device">
              <small>如果网页要求设备代码，请粘贴下方代码</small>
              <div className="device-code">{microsoft.flow.userCode}</div>
              <div className="actions">
                <Button onClick={() => guarded(microsoft.copy)}>
                  <Copy size={14} />
                  复制设备码
                </Button>
                <Button onClick={() => guarded(microsoft.reopen)}>
                  <Globe size={14} />
                  重新打开微软网页
                </Button>
              </div>
            </div>
          )}
          {microsoft.message && (
            <p role="status" className="microsoft-status">
              {microsoft.message}
            </p>
          )}
          {microsoft.error && (
            <div role="alert" className="notice error">
              {microsoft.error}
            </div>
          )}
          {!msEmbedded && (
            <div className="microsoft-config">
              <button
                type="button"
                className="text-button"
                onClick={() => ConfigOpen((value) => !value)}
              >
                <Settings2 size={13} />
                登录配置（Client ID）
                {s.settings.clientId || msConfigured ? (
                  <span className="ok-text">已配置</span>
                ) : (
                  <span className="warn-text">未配置</span>
                )}
              </button>
              {configOpen && (
                <div className="microsoft-config-panel">
                  <p>
                    微软登录需要一个属于 KXL 的 Azure 应用 Client
                    ID。没有它时，官方不会允许任何启动器读取 Minecraft 档案。
                  </p>
                  <Field
                    label="Microsoft Client ID"
                    hint="Azure 应用注册里的应用程序（客户端）ID，格式为 GUID。"
                  >
                    <Input
                      value={clientId}
                      onChange={(e) => ClientId(e.target.value)}
                      placeholder="xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx"
                      spellCheck={false}
                    />
                  </Field>
                  <div className="actions">
                    <Button
                      primary
                      onClick={() => {
                        const value = clientId.trim();
                        if (
                          !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(
                            value,
                          )
                        ) {
                          E(
                            "Client ID 必须是 Azure 应用的 GUID，例如 00000000-0000-0000-0000-000000000000。",
                          );
                          return;
                        }
                        s.updateSettings({ clientId: value });
                        ClientId(value);
                        MsConfigured(true);
                        E("");
                        ConfigOpen(false);
                        s.notify("Microsoft Client ID 已保存，现在可以登录");
                      }}
                    >
                      保存并使用
                    </Button>
                    <Button
                      onClick={() =>
                        guarded(() =>
                          external(
                            "https://portal.azure.com/#view/Microsoft_AAD_RegisteredApps/ApplicationsListBlade",
                          ),
                        )
                      }
                    >
                      打开 Azure
                    </Button>
                  </div>
                  <small>
                    在 Azure 中启用「公共客户端设备授权」，并为应用授予
                    Minecraft 服务权限。Client ID 不是密码，可安全保存在本机。
                  </small>
                </div>
              )}
            </div>
          )}
          <small>密码只在微软网页输入；关闭窗口会取消本次登录。</small>
        </div>
      ) : tab === "离线" ? (
        <Field label="用户名" hint="3–16 位字母、数字或下划线">
          <Input
            autoComplete="username"
            value={name}
            maxLength={16}
            onChange={(e) => N(e.target.value)}
            onKeyDown={(e) => {
              if (
                e.key === "Enter" &&
                !e.nativeEvent.isComposing &&
                validOfflineName &&
                !busy
              )
                void doLogin();
            }}
          />
        </Field>
      ) : (
        <>
          <Field label="认证服务器地址">
            <Input
              value={server}
              onChange={(e) => {
                SV(e.target.value);
                AuthMeta(null);
                PR([]);
                PF("");
              }}
              type="url"
            />
          </Field>
          <div className="chips">
            <Button
              busy={checking}
              onClick={() =>
                guarded(async () => {
                  await checkServer();
                })
              }
            >
              检查认证服务器
            </Button>
            <Button onClick={() => SV("https://littleskin.cn/api/yggdrasil")}>
              LittleSkin
            </Button>
          </div>
          {authMeta && (
            <div className="notice">
              <ShieldCheck size={15} />
              已识别：{authMeta.name}
            </div>
          )}
          <Field label="邮箱或用户名">
            <Input
              autoComplete="username"
              value={email}
              onChange={(e) => EM(e.target.value)}
            />
          </Field>
          <Field label="密码">
            <Input
              autoComplete="current-password"
              type="password"
              value={password}
              onChange={(e) => PW(e.target.value)}
            />
          </Field>
          {profiles.length > 0 && (
            <Field label="选择角色">
              <ChoiceSelect
                aria-label="外置认证角色"
                className="input"
                value={profile}
                onValueChange={(selectedValue) => PF(selectedValue)}
              >
                {profiles.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name}
                  </option>
                ))}
              </ChoiceSelect>
            </Field>
          )}
          <p className="muted">
            <ShieldCheck size={14} /> 账号密码只会发到上面填的登录地址。
          </p>
        </>
      )}
      {error && (
        <div role="alert" className="notice error">
          {error}
        </div>
      )}
    </Modal>
  );
}
function Pack({ path }) {
  const s = useStore();
  const [info, I] = useState(null);
  const [name, N] = useState("");
  const [error, E] = useState("");
  const [busy, B] = useState(false);
  useEffect(() => {
    let current = true;
    I(null);
    E("");
    api("inspect_pack", { path })
      .then((v) => {
        if (!current) return;
        I(v);
        N(v.name);
      })
      .catch((e) => { if (current) E(String(e)); });
    return () => { current = false; };
  }, [path]);
  return (
    <Modal
      title="安装整合包"
      footer={
        <>
          <Button
            disabled={busy}
            onClick={() => {
              s.hide();
            }}
          >
            取消
          </Button>
          <Button
            primary
            busy={busy}
            disabled={!info}
            onClick={() =>
              guarded(async () => {
                B(true);
                s.hide();
                try {
                  const instance = await api("import_pack", {
                    path,
                    name,
                    settings: s.settings,
                    curseforgeKey: s.settings.curseforgeKey,
                  });
                  useStore.setState({ selected: instance.id });
                  s.setPage("library");
                } finally {
                  // 即使资源下载阶段失败，实例目录可能已经建好；先刷新再报错，
                  // 避免“装完了但版本列表里没有”。
                  await s.refresh().catch(() => {});
                  B(false);
                }
              })
            }
          >
            确认安装
          </Button>
        </>
      }
    >
      {info ? (
        <>
          <Badge>{info.format}</Badge>
          <h2>{info.name}</h2>
          {[
            ["游戏版本", info.version],
            ["加载器", info.loader],
            ["资源数量", String(info.count)],
          ].map(([k, v]) => (
            <div className="kv" key={k}>
              <span>{k}</span>
              <b>{v}</b>
            </div>
          ))}
          <Field label="新实例名称">
            <Input value={name} onChange={(e) => N(e.target.value)} />
          </Field>
        </>
      ) : !error && <p>正在识别整合包…</p>}
      {error && <div className="notice error">{error}</div>}
    </Modal>
  );
}
function RemoveInstance({ id }) {
  const s = useStore();
  const instance = s.instances.find((i) => i.id === id);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function remove() {
    setBusy(true);
    setError("");
    try {
      await api("delete_instance", { id, directoryId: s.directoryId });
      s.hide();
      s.notify(
        `已${instance?.externalVersion ? "移除" : "删除"} ${instance?.name ?? "版本"}`,
      );
      await s.refresh().catch(() => s.notify("版本列表刷新失败，请重新打开版本页。"));
    } catch (failure) {
      setError(String(failure).replace(/^Error: /, ""));
      setBusy(false);
    }
  }
  return (
    <Modal
      title={instance?.externalVersion ? "移除版本" : "删除版本"}
      footer={
        <>
          <Button disabled={busy} onClick={s.hide}>取消</Button>
          <Button
            primary
            busy={busy}
            disabled={busy || !instance}
            onClick={remove}
          >
            {instance?.externalVersion ? "移除版本" : "永久删除"}
          </Button>
        </>
      }
    >
      <p>
        {instance?.externalVersion ? (
          `从列表中移除 ${instance.name}，原游戏目录中的版本、存档和模组会保留。`
        ) : (
          <>
            永久删除 {instance?.name ?? "这个版本"} 的整个实例目录，包括其中的
            Mod、资源包、存档和配置，不会放入回收站，删除后无法恢复。自定义运行目录中的文件会保留。
          </>
        )}
      </p>
      <div className="notice">
        账号资料、共享目录和其他实例不会被删除。正在运行的游戏需要先退出。
      </div>
      {error && <div className="notice error" role="alert">{error}</div>}
    </Modal>
  );
}
function RemoveAccount({ id }) {
  const s = useStore();
  return (
    <Modal
      title="移除账号"
      footer={
        <>
          <Button onClick={s.hide}>取消</Button>
          <Button
            primary
            onClick={() =>
              guarded(async () => {
                await api("delete_account", { id });
                await s.refresh();
                s.hide();
              })
            }
          >
            移除
          </Button>
        </>
      }
    >
      <p>
        移除 {s.accounts.find((a) => a.id === id)?.name}{" "}
        的登录记录？游戏和存档都会留着。
      </p>
    </Modal>
  );
}

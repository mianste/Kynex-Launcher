import React from "react";
import ReactDOM from "react-dom/client";
import { Splash } from "./app/Splash";
import { api, desktop } from "./lib/bridge";
import "./tokens.css";
import "./app/splash.css";
class ErrorBoundary extends React.Component {
  state = { error: "" };
  static getDerivedStateFromError(error) {
    return { error: error.message };
  }
  render() {
    return this.state.error ? (
      <div className="fatal">
        <h1>KXL 暂时无法显示界面</h1>
        <p>{this.state.error}</p>
        <button onClick={() => location.reload()}>重新载入</button>
        {desktop && (
          <button
            onClick={() => {
              void api("hotfix_rollback").then(() => location.reload());
            }}
          >
            回退界面补丁
          </button>
        )}
      </div>
    ) : (
      this.props.children
    );
  }
}
// 生产版关闭 WebView2 默认右键菜单（返回/刷新/另存为/打印），开发版保留方便调试。
if (!import.meta.env.DEV) {
  window.addEventListener(
    "contextmenu",
    (event) => {
      event.preventDefault();
    },
    { capture: true },
  );
}
// Keep the splash in its own boundary so loading the full UI cannot restart it.
const App = React.lazy(() =>
  import("./app/App").then(({ App }) => ({ default: App })),
);
function Startup() {
  const [splash, setSplash] = React.useState(() =>
    !new URLSearchParams(location.search).has("nosplash"),
  );
  const [ready, setReady] = React.useState(false);
  const finish = React.useCallback(() => setSplash(false), []);
  return (
    <>
      {splash && <Splash ready={ready} finish={finish} />}
      <React.Suspense fallback={null}>
        <App splash={splash} ready={ready} setReady={setReady} />
      </React.Suspense>
    </>
  );
}
ReactDOM.createRoot(document.getElementById("root")).render(
  <ErrorBoundary>
    <Startup />
  </ErrorBoundary>,
);

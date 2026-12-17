# 直投的 DLNA 控制点使用 UPnPCast（JitPack）

直投（ADR-0002）需要一个 DLNA/UPnP 控制点：用 SSDP 发现局域网渲染器，再把采集站的播放地址通过 `AVTransport.SetAVTransportURI` 推给电视。自研 SSDP + SOAP 控制点的成本远大于收益，故选用现成库。候选中的 **UPnPCast**（`yinnho/UPnPCast`，Kotlin、MIT、协程 API、库内自带 MulticastLock 与短端口回退）被采用，mmupnp 未被采用（Java 老库、无协程 API、维护沉寂）。

## Considered Options

- **mmupnp**：被否决——需要自己写发现线程与组播锁处理，协程桥接工作量大。
- **Cling / 4thline**：被否决——已停止维护，且体积大。
- **自研 SSDP + SOAP 控制点**：被否决——重复造轮子，且这部分正是本项目不打算投入质量成本的部分。
- **Maven Central 的 `com.yinnho.upnpcast:upnpcast`**：被否决——停更在 1.1.2，缺 `getPlaybackState()` 等 1.3.0 才有的 API。

## Consequences

- 依赖来自 **JitPack**（`com.github.yinnho:UPnPCast:v1.3.0`），是 `settings.gradle.kts` 里唯一一个非 google/mavenCentral 的仓库。JitPack 构建产物不可变但仓库本身可靠性弱于 Maven Central；库作者恢复 Maven Central 发布后应迁回。
- 库的 manifest 会合并 `usesCleartextTraffic=true`、`INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE`、`CHANGE_WIFI_MULTICAST_STATE`。本仓库已在自身 manifest 显式声明这些权限与明文开关（采集站有 http 明文、电视侧也常只支持 http），避免库变更后权限静默失效。
- 库实例与承载 UI 的 Activity 同生命周期（`init`/`cleanup` 在 `MainActivity`）。投屏**状态**由应用级的 `CastController` 持有，因此离开播放页不会中断投屏请求；但旋转屏幕会重建 Activity，库与状态一起重置，电视上的播放不受影响，只是手机端的投屏控制条消失。
- 库在 `init` 时就持有组播锁并开始可被搜索，即使用户从不投屏。为避免整个会话持锁，后续可改为首次投屏时才 `init`。
- 直投失败最常见的原因是播放源防盗链（电视侧拉流 403），库无法修复；UI 只提示改选设备/换源，真正的兜底是后续票的 **中转投屏**。
- 库是集成性质依赖，按 spec Testing Decisions 不做自动化测试：本仓库只测其上方的一层（`DlnaCastApi` seam + `CastLogic` 状态机），DLNA 收发本身走手动验证清单。

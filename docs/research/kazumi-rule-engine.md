# Predidit/Kazumi 规则 JSON 与规则引擎语义调研

> 用途：为 FreeTV issue #39「Kazumi 规则引擎语义调研」的事实底座，供「定稿规则格式与解析引擎规格」决策票引用。
> 调研日期：2026-12-18。全部结论来自只读抓取（`gh api`），未改动 FreeTV 仓库、未发布任何评论。

## 0. 调研对象与证据标注约定

| 对象 | 版本/快照 | 说明 |
| --- | --- | --- |
| `Predidit/Kazumi` 源码 | `main` @ `67a846c2742ecf4c72048e70026e05b85e44aa3d`（2026-12-18，提交信息 `chore(darwin): update media-kit for libmpv 0.7.0 (#2967)`） | 下文简称 **Kazumi@main**；行号均指该快照 |
| 最新 Release | `2.5.0`（2026-12-13） | `gh api repos/Predidit/Kazumi/releases/latest` |
| 规则仓库 | `Predidit/KazumiRules` @ `main`（92 个 `.json`，其中 `index.json` 只在册 14 条） | 规则样本：`mandao / xfdm / libvio / blbl / xzh / LMM / moonci / bili…` 等 |
| 历史版本 | tag `1.0.0 / 1.3.6 / 1.9.3 / 2.0.0 / 2.5.0` | 用于还原字段语义演变 |
| 官方文档 | `Predidit/kazumi-website` 仓库 `src/content/docs/rules/*.md`、`src/content/docs/architecture/video-parser.md`（即 https://kazumi.app/docs/... 的源文件） | 文档原文与源码不一致处单独标注 |
| XPath 库 | `simonkimi/xpath_selector`（`pubspec.yaml:54-55` 依赖 `xpath_selector: ^3.0.2`、`xpath_selector_html_parser: ^3.0.1`；上游仓库 `xpath_selector/pubspec.yaml` 版本即 `3.0.2`） | 下文行号指该库 `master`（=3.0.2） |
| 播放器 | `Predidit/media-kit` @ `cb24ad3…`（`pubspec.yaml:95-99` 指向的 fork） | 仅用于确认 `adBlocker` 落点 |

标注约定：**【源码确认】**＝在 Kazumi@main（或注明的 tag/库）源码中直接读到；**【文档确认】**＝官方文档仓库原文；**【规则样本】**＝KazumiRules 中的真实规则；**【推测】**＝无直接证据的推断；**【未找到】**＝查过但没找到。

### 票面问题 → 本文章节速查

| 票面 bullet | 见章节 |
| --- | --- |
| 规则 JSON 每个字段语义 + 源码读取但 README 未列出的字段 | §1 |
| XPath 命中元素如何取值 / `@keyword` 替换与编码 / baseURL 与相对链接拼接 | §2 |
| 搜索 → 详情 → 线路/选集 → 播放地址完整链路 | §3 |
| `useNativePlayer` / `useWebview` / `usePost` / `useLegacyParser` / `muliSources` 的行为差异；视频真实地址提取（JS hook / 拦截 / legacy iframe） | §4、§5 |
| referer / User-Agent / antiCrawler 请求头构造；API level 5 的 HLS 广告过滤机制 | §6、§7 |
| 规则/引擎已知限制（XPath 只支持 `//` 开头？语法不完整处） | §8 |
| 错误处理：规则解析失败、搜索无结果、请求失败如何区分/呈现 | §9 |
| 未找到 / 未覆盖 | §10 |

---

## 1. 规则 JSON 字段语义（逐字段）

### 1.1 结论摘要

1. **Kazumi 规则格式已经过三代演进**：① `api 1~5` 的「纯 XPath + 开关」时代（`useLegacyParser`、`referer`、`adBlocker` 分别对应 api≥3、≥3、≥5，见 KazumiRules README 能力表）；② **api 6~7** 的反反爬虫时代；③ **api 8~10** 的「XPath / API 双模式统一运行时」时代（`searchMode` / `chapterMode` / `searchApiConfig` / `chapterApiConfig`，api 8 = 统一运行时、9 = `sourceTemplate`、10 = m3u8 增强）。**【源码确认】** 见 §1.4 提交证据。
2. **`muliSources`、`useWebview` 是从 v1.0.0 起就没有任何运行时读取点的死字段**；`useNativePlayer` 在 v1.0.0~v1.9.3 有真实语义（关闭则用 WebView 当播放器），2.0.0 起标为 `Deprecated (always true)`，main 上只保留做导入导出兼容。**【源码确认】**
3. **源码实际读取、但规则仓库 README / 规则开发文档没有以 JSON 字段名列出**的字段有：`adBlocker`、`searchMode`、`chapterMode`、`searchApiConfig`（含 7 个子字段）、`chapterApiConfig`（含 15+ 个子字段）、`antiCrawlerConfig`（含 9 个子字段）；以及规则目录 `index.json` 的 `author`、`lastUpdate`、`antiCrawlerEnabled`、`useNativePlayer`。**【源码确认】**
4. **规则样本里的 `"deprecated": true` 在 Kazumi 源码中没有任何读取点**（`lib/plugins/` 全域 grep 无命中）；它是规则仓库侧标记：`index.json` 只在册 14 条有效规则，带 `deprecated` 的规则文件（如 `mandao.json`、`xfdm.json`、`libvio.json`、`bnl.json`）不在目录中，但文件仍保留。**【源码确认】+【规则样本】**

### 1.2 字段总表（读取点均在 `lib/plugins/plugins.dart` 的 `Plugin` 类，除非另注）

`Plugin.fromJson`（`lib/plugins/plugins.dart:80-119`）是唯一入口；`toJson`（`:150-182`）是持久化出口。

| JSON 字段 | 源码属性/类型 | 默认值（fromJson） | 真实语义与生效位置 | 证据 |
| --- | --- | --- | --- | --- |
| `api` | `String api` | `'1'`（`json['api']?.toString()`，允许数字） | 规则 API 级别。**唯一用途**：`bool get requiresNewerClient => int.parse(api) > ApiEndpoints.apiLevel;`（`:186`），当前 `ApiEndpoints.apiLevel = 10`（`lib/request/config/api_endpoints.dart:8`）。非数字 `api` 会让 `int.parse` 抛 `FormatException`（导入时被捕获为失败条目；目录更新时记 `invalid API level` 并判失败，`lib/plugins/plugins_controller.dart:408-422`）。编辑器保存时若任一模式为 `api`，强制写成当前 `apiLevel`（`lib/pages/plugin_editor/plugin_editor_page.dart:971-975`）。 | 源码确认 |
| `type` | `String type` | `'anime'` | **仅存储与回写，全仓无任何分支判断**；所有规则都按番剧处理。 | `plugins.dart:83,153`；grep 结果 |
| `name` | `String name` | `''` | 规则身份键：`pluginNameKey(name)=name.toLowerCase()`（`:17`）；导入要求非空（`lib/services/plugin/plugin_import_parser.dart:165-167`）；目录下载校验下载到的 `name` 与目录项一致（`plugins_controller.dart:395-406`）；Cookie、失效跟踪、日志均以它为主键。 | 源码确认 |
| `version` | `String version` | `''` | 只用于与目录 `version` 比较是否需要更新（`needUpdate`，`plugins_controller.dart:317-323`）；不参与执行。 | 源码确认 |
| `muliSources`（原拼写，非 multi） | `bool muliSources` | `true` | **死字段**。Kazumi@main 仅在 `plugins.dart` 字段声明/构造与 `plugin_editor_page.dart` 状态保留（`:223,336,982`）出现；**从未参与任何逻辑**。v1.0.0 同样只在编辑器里读写。含义**【未找到】**（推测是作者早期预留的"多源"开关，从未实现）。 | 源码确认 |
| `useWebview` | `bool useWebview` | `true` | **死字段**（同上）。main 的字段注释为 `Legacy schema field retained for rule import/export compatibility.`（`plugins.dart:28-29`）。 | 源码确认 |
| `useNativePlayer` | `bool useNativePlayer` | `true` | **main 上不改变任何行为**（注释同 `legacy schema field`，`plugins.dart:31-32`）。历史：v1.0.0~v1.9.3 有效（见 §4.1）；2.0.0 标注 `/// Deprecated (always true)`；`82bc184e`（2026-07-04）删除运行时用途。目录项 `PluginHTTPItem.useNativePlayer` 也只是被解析后未在 UI 使用（`lib/modules/plugin/plugin_http_module.dart:4,26`）。 | 源码确认（含历史 tag） |
| `usePost` | `bool usePost` | `false` | 仅影响 **XPath 模式的搜索请求**：`true` 时把 `searchURL` 的 query 拆下做成 `application/x-www-form-urlencoded` 的 POST body（见 §2.2 / §4.2）；API 模式不读它；章节请求永远是 GET。 | `xpath_rule_strategy.dart:50-79` |
| `useLegacyParser` | `bool useLegacyParser` | `false` | 只影响**视频嗅探阶段的 WebView 解析器选择**（legacy iframe 解析 vs 现代 JS hook 解析），不影响搜索/选集 HTTP 请求。在线播放 `lib/pages/video/video_controller.dart:606-610` 与下载 `lib/pages/download/download_controller.dart:591` 都传 `currentPlugin.useLegacyParser`。 | 源码确认 |
| `adBlocker` | `bool adBlocker` | `false` | HLS 广告过滤开关。在线播放 `adBlockerEnabled = forceAdBlocker || currentPlugin.adBlocker`（`video_controller.dart:619-620,640`），下载同理（`download_controller.dart:643-644`）。 | 源码确认 |
| `userAgent` | `String userAgent` | `''` | **只用于播放器、下载器请求**；空则每次 `getRandomUA()`。`Plugin.buildHttpHeaders()`（`plugins.dart:263-268`）与 `PlaybackInitParams.httpHeaders`（`video_controller.dart:633-639`）。**不用于搜索/选集 HTTP 请求**（那些用随机 UA），**也不用于嗅探 WebView**（WebView 固定 `getRandomUA()`）。规则编辑器提示文案即「仅用于播放器和下载器」（`plugin_editor_page.dart:119-120`）。 | 源码确认 |
| `baseURL` | `String baseUrl` | `''` | 两个用途：① 规则 HTTP 请求（搜索、选集）固定发 `referer: '${baseUrl}/'`（`rule_engine.dart:309-311`）；② 相对链接解析基准（`normalizeEpisodeUrl(baseUrl, raw)`，见 §2.3）。**不用于拼 searchURL**（searchURL 必须是完整绝对 URL）。注意代码直接字符串拼 `'${baseUrl}/'`，若规则写 `https://x.com/` 会得到 `https://x.com//`（无害但确实是拼出来的）。 | 源码确认 |
| `searchURL` | `String searchURL` | `''` | XPath 搜索 URL，含 `@keyword` 占位。要求替换后是带 scheme+host 的绝对 URL（`xpath_rule_strategy.dart:58-64`）。也被验证码 WebView 加载与「在浏览器打开」使用（`source_captcha_flow.dart:27-28`、`source_sheet.dart:104-109`）。 | 源码确认 |
| `searchList` | `String searchList` | `''` | XPath：在**文档根**上查，取 `.nodes` 作为结果条目集合。空选择器 → `XPathRuleFormatException(invalidSelector)`。 | `xpath_rule_strategy.dart:114-118,296-303` |
| `searchName` | `String searchName` | `''` | XPath：在**每个 searchList 节点**上查，取第一个命中节点的 `.text.trim()`。 | `:122-127` |
| `searchResult` | `String searchResult` | `''` | XPath：在每个 searchList 节点上查，取第一个命中节点的 `attributes['href']`（`.trim()`）。它就是下一步请求的「详情页 / 播放页 URL」。 | `:128-133` |
| `chapterRoads` | `String chapterRoads` | `''` | XPath：在详情页文档根上查，取 `.nodes`，每个命中节点 = 一条播放线路。 | `:160-164` |
| `chapterResult` | `String chapterResult` | `''` | XPath：在每条线路节点上查，取 `.nodes`，每个命中节点 = 一集；取 `attributes['href']` 作页面 URL、取 `.text` 去空白作集名。 | `:170-189` |
| `referer` | `String referer` | `''` | **只用于播放器/下载器请求**（同 `userAgent`）：`buildHttpHeaders()` 非空时带 `'referer': referer`；并透传给 `PlaybackInitParams.referer`（`video_controller.dart:637-642`）。**规则 HTTP 请求的 referer 不是它，而是 `baseURL + '/'`。** | 源码确认 |
| `searchMode` | `String searchMode` | `'xpath'`（`RuleMode.normalize`：仅当值严格等于 `'api'` 时为 `api`，其余一律 `xpath`，`api_rule_config.dart:1-8`） | 搜索阶段走 XPath 策略还是 API 策略（`rule_engine.dart:43-48, 71-73`）。**api≤7 的旧规则没有该字段 → 归一为 xpath，向后兼容。** | 源码确认 |
| `chapterMode` | `String chapterMode` | `'xpath'` | 选集阶段走 XPath 还是 API 策略（`rule_engine.dart:137-142, 157-164`）。可与 searchMode 自由混用（`test/rule_engine_test.dart:39-70` 四组合矩阵）。 | 源码确认 |
| `searchApiConfig` | `ApiSearchConfig` | 仅当 `json['searchApiConfig'] is Map` 才解析，否则默认空配置 | API 搜索配置（见 §1.3）。 | 源码确认 |
| `chapterApiConfig` | `ApiChapterConfig` | 同上 | API 选集配置（见 §1.3）。 | 源码确认 |
| `antiCrawlerConfig` | `AntiCrawlerConfig` | `AntiCrawlerConfig.empty()`（`enabled=false`） | 反反爬虫（验证页检测 + 验证码流程），**只在 XPath 搜索路径生效**（见 §6.3）。 | 源码确认 |

> 补充：`toJson` 总是写出 `searchMode`/`chapterMode`/`antiCrawlerConfig`；`searchApiConfig` 仅在 `searchMode==api` 或 `request.url` 非空时写出，`chapterApiConfig` 同理（`plugins.dart:173-180`）。**未知字段（含 `deprecated`）在 App 内保存一次后会被丢弃**，因为 `toJson` 是白名单重建。**【源码确认】**

### 1.3 源码读取但 README/规则开发文档未以 JSON 字段名列出的字段

#### `searchApiConfig`（`lib/plugins/api_rule_config.dart:72-107`，执行 `api_rule_strategy.dart`）

| 字段 | 默认 | 语义 |
| --- | --- | --- |
| `request.method` | `'GET'`（大写化） | 仅 `GET`/`POST`，否则 `ApiRuleFormatException('仅支持 GET/POST…')` |
| `request.url` | `''` | 模板字符串；不能为空；渲染后必须是带 scheme+host 的绝对 URL |
| `request.headers` | `{}` | 模板化的字符串 map |
| `request.query` | `{}` | 模板化的查询参数 map（值可以是数字等非字符串；`@var` 独占整个值保留原类型） |
| `request.bodyType` | `'none'` | `none`/`json`/`form`（其他值归一为 `none`）；仅 POST 且非 `none` 时发送 body，未显式提供 `content-type` 时补 `application/json` 或 `application/x-www-form-urlencoded`（`rule_engine.dart:319-331`） |
| `request.body` | `null` | 任意 JSON 值，递归模板化 |
| `listPath` | `'$.data[*]'` | 受限 JSONPath，取「条目数组」 |
| `namePath` | `'$.name'` | 相对单个条目，取名称（`_stringValue` 非字符串转 `toString()`，trim） |
| `sourcePath` | `'$.url'` | 相对单个条目，取「来源值」 |
| `sourceTemplate` | `''`（trim 后） | **api≥9**。非空时必须包含 `@source`（`api_rule_strategy.dart:146-149`），否则报 `详情页地址模板必须引用 @source`；`src = template.replaceAll('@source', Uri.encodeComponent(source))`（`:173-176`，纯替换，所以 `@source` 可紧跟字母） |

#### `chapterApiConfig`（`api_rule_config.dart:134-239`，执行 `api_rule_strategy.dart:192-484`）

- 公共：`request.*`（同上）；`format`＝`'nested'`（默认，其余非 `'delimited'` 都归一为 nested）。
- `nested`：`roadsPath`（默认 `$.data.roads[*]`，**可为空字符串表示整份响应就是一条线路**，`:239-242`）、`roadNamePath`（`$.name`）、`episodesPath`（`$.episodes[*]`）、`episodeNamePath`（`$.name`）、`episodeUrlPath`（`$.url`，**可为空字符串，此时必须提供 `episodePage`**，否则报 `必须配置播放入口地址路径或播放页地址模板`，`:474-480`）。
- `delimited`：`roadNamesPath`、`roadEpisodesPath`（两者必填且必须是合法 JSONPath）、`roadSeparator`（`$$$`）、`episodeSeparator`（`#`）、`fieldSeparator`（`$`）；分隔符不可为空。拆分规则：先按 `roadSeparator` 分线路、再按 `episodeSeparator` 分集、条目内按**第一次出现**的 `fieldSeparator` 分成 `名称 | 地址`（`:339-361`）。
- `variables`：`Map<String, String>`，对**整份章节响应**求值的命名 JSONPath（`$.data.slug` 等）；未匹配到值直接报 `章节响应变量 X 未匹配到值`（`:201-209`）。
- `episodePage`：`{url, query}`。`url` 非空（空则报错）；渲染时变量集 = `{source} ∪ variables ∪ {episodeUrl: rawUrl, roadIndex(0-based), roadNumber(1-based), episodeIndex, episodeNumber}`（`:422-429`）；`url` 中 `@var` 用 `Uri.encodeComponent` 编码；`query` 渲染后值与 URL 自带 query 合并（`page.query` 优先），再做 `normalizeEpisodeUrl`（`:430-445`）。

#### `antiCrawlerConfig`（`lib/plugins/anti_crawler_config.dart:25-84`）

`enabled`(false)、`captchaType`(1)、`captchaImage`、`captchaInput`、`captchaButton`、`captchaDetectType`(1)、`captchaDetectValue`、`captchaScript`。常量：`captchaType` 1=imageCaptcha、2=autoClickButton、3=customJavaScript；`captchaDetectType` 1=xpath、2=text、3=regex。规则仓库里实际出现的是「缺省 detect 字段只写前四项」的老写法（如 `xfdm.json` 只写 `enabled/captchaType/captchaImage/captchaInput/captchaButton`，其余取默认）与「完整写法」（`LMM.json`：`captchaType:2, captchaDetectType:2, captchaDetectValue:"statics/js/search.js"`）。**【规则样本】**

#### 规则目录 `index.json` 字段（`lib/modules/plugin/plugin_http_module.dart:1-31`、`lib/request/apis/plugin_catalog_api.dart:21-46`）

`name`、`version`、`useNativePlayer`、`author`、`lastUpdate`、`antiCrawlerEnabled`（若条目带 `antiCrawlerConfig` map 则读其 `enabled`，否则读顶层 `antiCrawlerEnabled`）。`antiCrawlerEnabled` 在规则商店/目录视图用于显示角标（`lib/pages/plugin_editor/plugin_catalog_view.dart:315`）；`author`、`lastUpdate`、`useNativePlayer` 解析后未被使用。**【源码确认】**

### 1.4 API level 与字段引入时间线（证据）

| 级别/时间 | 变化 | 证据 |
| --- | --- | --- |
| api 1→2 | `usePost`（KazumiRules README 能力表） | KazumiRules `README.md` 表格；提交 `4eba9468`（2024-09-02 `add POST/GET switcher`） |
| api 3 / `fb86a647`、`47dd0a83`（2024-10-08） | `useLegacyParser`、`referer` | KazumiRules README；两个提交标题 `add legacy parser`、`add referer support in plugin` |
| api 5 / `9d84fbd7`（2025-12-11，`feat: add HLS ad filter support (#1557)`） | `apiLevel 4→5`，新增 `adBlocker`、全局 `forceAdBlocker` 设置，接 media-kit `PlayerConfiguration.adBlocker` | 提交说明与 patch（`lib/request/api.dart`：`apiLevel = 4`→`5`） |
| api 6 / 7 | 反反爬虫（验证码）等（`ee71a865` 2026-03-07 `feat: captcha (#1853)`、`b37320a0` 2026-07-28 `feat: captcha enhance (#2406)`）；仓库中已有 `api:"6"`、`api:"7"` 规则 | 提交历史 + 规则样本 |
| api 8 / `82bc184e`（2026-07-04，`feat(rules): unify XPath and API rule runtime (#2303)`） | `apiLevel 7→8`；`RuleEngine` + `XPathRuleStrategy` + `ApiRuleStrategy`；新增 `searchMode/chapterMode/searchApiConfig/chapterApiConfig`；`useWebview/useNativePlayer` 改注 legacy；官网文档称「API 规则基础能力自 API level 8 起」 | 提交 patch + `lib/services/plugin/*` + `develop-api-rules.md` |
| api 9 / `ff859472`（2026-10-14，`feat(rules): build API search detail URLs from bare ids (#2693)`） | `apiLevel 8→9`；`sourceTemplate`；文档称需 Kazumi v2.3.9 | 提交 patch + 文档 |
| api 10 / `b0545471`（2026-12-07，`feat: m3u8 enhance (#2942)`） | `apiLevel 9→10`；m3u8 解析/非 GET 播放列表本地化/嵌套 m3u8 下载等 | 提交 patch（改 `m3u8_parser.dart`、五个 WebView impl、`download_manager.dart`） |
| 现状 | `ApiEndpoints.apiLevel = 10`，而 **KazumiRules README 的能力表仍只写到 api 5**（「HLS Ad Filtering 自 API Level 5」），官网文档也仍写「API 规则自 level 8」 | 源码 + 文档 |

---

## 2. XPath 选择器取值方式、占位符与 URL 拼接

### 2.1 每个选择器命中后取什么

全部在 `lib/services/plugin/xpath_rule_strategy.dart`。取节点统一用 `xpath_selector_html_parser` 给 `Element` 加的扩展 `queryXPath(xpath)` → `HtmlXPath.node(this).query(xpath)`，最后取 `.nodes` 或 `.node`（第一个）。

| 选择器 | 查询起点 | 调用 | 取值 | 空结果/失败行为 |
| --- | --- | --- | --- | --- |
| `searchList` | `parse(raw).documentElement`（`<html>`） | `root.queryXPath(searchList).nodes`（`:114-118`） | 节点列表 | 无命中 → 结果 0 条 → `NoResultException` |
| `searchName` | 每个 searchList 命中的 `Element` | `node.queryXPath(searchName).node`（`:122-126`） | `?.text?.trim() ?? ''`（**后代文本拼接**，见库 `XPathNode.text` 文档 `xpath_selector_lib/src/model/base.dart:47-48`） | 命中为空 → 名称空 → 跳过该条并记诊断 `搜索节点 i 缺少名称或来源，已跳过` |
| `searchResult` | 同上 | `node.queryXPath(searchResult).node`（`:128-132`） | `?.attributes['href']?.trim() ?? ''` | 同上；**只取 `href`，不会取 `src`/`alt`/`data-*`** |
| `chapterRoads` | 详情页 `documentElement` | `root.queryXPath(chapterRoads).nodes`（`:160-164`） | 节点列表，每节点一条线路 | 无命中 → `roads` 为空 → `ChapterErrorException`（`rule_engine.dart:165-167`） |
| `chapterResult` | 每条线路节点 | `roadNode.queryXPath(chapterResult).nodes`（`:170-174`） | 每个命中节点的 `attributes['href']`（`:180`）作 `pageUrl`；节点 `text` 去全部空白（`replaceAll(RegExp(r'\s+'), '')`）作集名，空则 `第${i+1}集`（`:187-189`） | 缺 href → 跳过该集并记诊断；整条线路无有效集 → 跳过该线路 |

**结论（票面问题「文本/属性（href/src/alt 等）怎么取？」）**：引擎不提供「选择器语法层面指定取哪个属性」的通用能力——搜索名恒取文本、搜索链接/剧集链接恒取 `href`；其它属性（`src`、`alt`、`data-original` 等）**不支持**。若想拿到别的属性，只能像 `xzh.json` 那样选一个带 `href` 的元素（样本中 `chapterResult` 为 `//button/ancestor::html//link[@rel='canonical'] | //a` 的联合，或 `mutefun.json` 用 `.` 让 searchResult 取 searchList 节点自身）。**【源码确认】+【规则样本】**

另外两个小语义：
- 线路名称**没有 XPath 字段**，XPath 解析器一律合成 `播放线路${roads.length + 1}`（`:200-206`；1.9.3 时代是 `播放列表$count`，tag 1.9.3 `plugins.dart:213-216`）。
- 命中节点为元素，不是属性节点。若规则写 `//a/@href`、`//a/text()` 之类「末尾选择属性/文本节点」的写法，`queryXPath` 的 `attrs` 有值但 Kazumi 只读 `.nodes/.node`（仍是元素节点），所以取到的还是元素的 text/href，与写法意图不符——属于**不被支持但可能"碰巧能用"**的灰色地带（推测；库 `builder.dart:41-56` 的 `parseAttr` 只填充 `attrs`）。

### 2.2 `@keyword` 占位符

- **替换点只有一处**：`config.searchUrl.replaceAll('@keyword', Uri.encodeQueryComponent(keyword))`（`xpath_rule_strategy.dart:54-57`）。即**整个关键词做一次标准查询组件编码**，再对 URL 中出现的每一个 `@keyword` 做纯字符串替换；`@keyword` 可以出现在 query，也可以出现在 path（如 `xzh.json`：`https://xzhacg.com/search/@keyword/`）。**【源码确认】**
- 历史差异：v1.9.3 及以前是 `searchURL.replaceAll('@keyword', keyword)` **不编码**（tag 1.9.3 `plugins.dart:126`）；`3142d61b`（2026-04-07 `fix: search url encode`）才改为 `Uri.encodeQueryComponent(keyword)`。**【源码确认】**
- `usePost == true` 时：先对 query 部分替换 `@keyword` 并编码，然后 `uri.replace(query: null)` 作为 POST URL，`body = uri.queryParameters`（已解码的 map），`bodyType: 'form'`（`xpath_rule_strategy.dart:72-78`）。**所以 POST 形式是：URL 去掉整个 query，所有 query 参数原样成为表单字段**（官网文档也如此说明，`develop-rules.md` 末尾「POST 搜索」）。**【源码确认】+【文档确认】**
- API 模式的占位符不叫 `@keyword` 替换，而是统一模板渲染（见 §2.4）。**【源码确认】**

### 2.3 `baseURL` 与相对链接拼接（`lib/utils/episode_url.dart:10-58` `normalizeEpisodeUrl`）

**XPath 的章节 URL 与播放页 URL 都不做简单字符串拼接**，而是走 `normalizeEpisodeUrl(baseUrl, raw)`（`xpath_rule_strategy.dart:85, 188`；`video_controller.dart:462-465`；`plugins.dart:258-260`）。规则（含单测 `test/episode_url_test.dart`）：

1. 空白输入 → `''`。
2. `raw` 本身是绝对 http(s) URL → 直接采用；否则用 `baseUri.resolve(trimmed)` 做标准 RFC 相对解析（`/play/1` → 站点根；`play/1` → 相对 baseURL 路径；`//cdn.x/p` → 继承 baseURL 协议）。
3. 若 baseURL 与解析结果**同 host、同端口（含都无显式端口）且协议不同**，把结果协议改成 baseURL 的协议（即规则里 http/https 统一跟随 baseURL，单测 `episode_url_test.dart:27-57`）；跨站 URL 不改协议。
4. 去掉空 query/空 fragment；保留有用 query；路径原样（含尾斜杠）；幂等。
5. baseURL 缺失/非法且 `raw` 为相对路径 → 原样返回 trim 后的输入（`episode_url_test.dart:131-133`）。

**与 v1.9.3 的差异**：1.9.3 是 `baseUrl + url` 字符串拼接（若 url 已含 baseUrl 则原样），章节 URL 还会把 `http` 强行换成 `https`（tag 1.9.3 `plugins.dart:182-190`），`video_controller.dart:76-81` 在播放页再次 `baseUrl + urlItem`。**FreeTV 对齐时建议以 main 的 `normalizeEpisodeUrl` 为准，不要复刻旧拼接。** **【源码确认】**

补充：`searchURL` **不经过** `normalizeEpisodeUrl`，必须自己就是绝对 URL（`Uri.tryParse` + `hasScheme && host.isNotEmpty`，`xpath_rule_strategy.dart:58-64, 86-92`）；详情页 URL（`searchResult` 的 href）作为 `source` 传给章节阶段时，由 `prepareChapterRequest` 的 `normalizeEpisodeUrl` 补全（`:85`）。

### 2.4 API 规则的模板与 JSONPath 语义（与 `@keyword/@source` 相关，一并给出）

- **受限 JSONPath**（`api_rule_strategy.dart:19-98` `RestrictedJsonPath.validate`）：必须以 `$` 开头；只允许 `.field`（字段名字符 `[A-Za-z0-9_$-]`）、`[整数]`、`[*]`、`['…']` / `["…"]`（带引号字段名，支持转义）。**不支持** `..` 递归、`[?(...)]` 过滤、`[a:b]` 切片、函数。非法写法抛 `ApiRuleFormatException`；读取用 `json_path` 包的 `JsonPath(expr).readValues`。**【源码确认】**（官网 `develop-api-rules.md` 的「Kazumi 支持的 JSONPath」表格一致）
- **模板语言**（`api_rule_strategy.dart:524-540` `_renderTemplate`）：正则 `(?<![A-Za-z0-9_])@([A-Za-z_][A-Za-z0-9_]*)`，即 `@name` 前不能紧跟字母数字下划线（所以 `a@x` 不替换、`/@x`、`-@x`、`@x.html` 会替换）；单遍 `replaceAllMapped`，替换结果不再二次解析。未定义变量 → `缺少模板变量 @name`。`encode: true` 时对值做 `Uri.encodeComponent`。
- **`_renderValue`**（`:498-522`）：字符串若**整体**是 `@var`，直接返回原始值（保留 int/bool 类型，用于 JSON body / query）；否则走字符串模板。List/Map 递归。
- 变量集：API 搜索 = `{keyword}`（`rule_engine.dart:46`）；API 选集 = `{source}`（`:140`）+ `variables` + 剧集序号变量（仅 `episodePage` 渲染时，`:422-429`）。
- **API 请求 URL / headers / query / body 一律先渲染再发**；`prepareRequest` 校验 method∈{GET,POST}、url 非空、渲染后是绝对 URL（`:112-138`）。
- `sourceTemplate` 的 `@source` 替换是 `replaceAll` + `Uri.encodeComponent`，**不走** `_renderTemplate`（所以 `@source` 可紧跟字母，如 `/GV@source`，`:173-176`）。

---

## 3. 搜索 → 详情 → 线路/选集 → 播放地址 完整链路

### 3.1 调用链（源码确认）

```
用户输入关键词（= Bangumi 条目的 nameCn，空则 name）
        │  lib/pages/info/source_sheet.dart:56-66  SourceSheet.initState → PluginSearchService.queryAllSource(keyword)
        ▼
PluginSearchService._queryPlugin(plugin, keyword)            lib/services/plugin/plugin_search_service.dart:73-95
        │  plugin.queryBangumi(keyword, shouldRethrow:true)
        ▼
Plugin.traceSearch → RuleEngine.search(config, keyword)      lib/plugins/plugins.dart:205-214, 234-249；lib/services/plugin/rule_engine.dart:36-96
        │  searchMode==api ? ApiRuleStrategy.prepareRequest/parseSearch
        │                : XPathRuleStrategy.prepareSearchRequest/parseSearch
        ▼
List<SearchItem>{ name, src }                                lib/modules/search/plugin_search_module.dart:5-13
        │  src = XPath: searchResult 节点的 href（原始值）
        │        API: sourcePath 原始值，若有 sourceTemplate 则已展开为完整 URL
        ▼
用户在来源列表点击某条结果 → SourceSheet._openSearchItem(plugin, searchItem)   lib/pages/info/source_sheet.dart:121-148
        │  plugin.queryChapterRoads(searchItem.src) —— 注意：src 就是「详情页/播放页 URL」
        ▼
RuleEngine.queryChapters(config, source)                    rule_engine.dart:130-181
        │  请求：XPath → GET normalizeEpisodeUrl(baseUrl, source)（不带 Cookie）
        │        API   → 渲染 chapterApiConfig.request（@source = 上一步 src）
        │  解析：XPath → chapterRoads 节点 = 线路，chapterResult 节点 = 剧集(href/文本)
        │        API   → nested / delimited → 每条剧集得 pageUrl（normalize 或 episodePage 模板）
        ▼
List<Road>{ name, data:[pageUrl...], identifier:[集名...] }   lib/modules/roads/road_module.dart
        │  空则 ChapterErrorException → Toast「未能获取播放列表，请重试或选择其他结果」(source_sheet.dart:133,144-147)
        ▼
路由 /video/，OnlineVideoPlaybackArgs{ bangumiItem, plugin, title, src, roads }    source_sheet.dart:134-143
        ▼
VideoPageController.changeEpisode(episode, currentRoad)     lib/pages/video/video_controller.dart:418-474
        │  _resolveOnlineEpisode: pageUrl = roadData.data[index]，集名 = identifier[index]（:315-334）
        │  urlItem = normalizeEpisodeUrl(currentPlugin.baseUrl, pageUrl)（:462-465）
        ▼
_resolveWithVideoSourceService(urlItem, offset, …)          video_controller.dart:589-673
        │  WebViewVideoSourceService.resolve(url, useLegacyParser: plugin.useLegacyParser, offset)  :606-610
        ▼
VideoSource{ url: 真实媒体地址, offset, format }             lib/services/video_source/video_source_service.dart:15-38
        │  PlaybackInitParams(videoUrl=source.url, httpHeaders={UA, referer?}, adBlockerEnabled, pageUrl, …)
        │  video_controller.dart:619-648
        ▼
PlayerController.init → PlayerPlaybackController.createVideoController → media-kit Player
                                                             lib/pages/player/controller/player_playback_controller.dart:276-312
```

其它入口：
- **历史记录恢复**：`HistoryPlaybackService` 直接用历史中保存的 `lastSrc` 再调 `plugin.queryChapterRoads(lastSrc)` 重建线路后进入播放页（`lib/services/player/history_playback_service.dart:75-91`）——所以 `src` 必须长期有效（是详情页/播放页 URL，或是 API 可重算的来源值）。
- **规则测试页**：`plugin.traceSearch(keyword)` 后自动拿**第一条结果的 `src`** 调 `plugin.traceChapters(firstItem.src)`（`lib/pages/plugin_editor/plugin_test_page.dart:115-137`）。说明官方心智模型就是「第一条结果的 src 应可被选集规则直接请求」。
- **验证码收割的快速路径**：验证通过后，若 `searchMode==xpath && !usePost`，先尝试用 WebView 收割到的 HTML 直接 `parseSearch`（`rule_engine.dart:103-128` `tryParseHarvestedSearch`，被 `Plugin.parseHarvestedSearch` 暴露）；解析不出结果则回落重新搜索。

### 3.2 「详情页怎么抓——是不是第一章的 href？」（逐点回答）

- **不是「第一章」**。`SearchItem.src` 来自 `searchResult` 选择器命中的 `href`，真实语义是「作品级入口」：官网文档明确它可以是**详情页**，也可以是「立即播放」入口，取决于站点结构与规则写法（`develop-rules.md` 的 IMPORTANT 段与 result02/result03 截图说明：「如果 `SearchResult` 指向详情页，Kazumi 将在详情页中解析线路和剧集；如果它指向『立即播放』入口，Kazumi 将在播放页中解析线路和剧集」）。**【文档确认】+【源码确认】**
- 抓取方式：**一次普通 GET**（`prepareChapterRequest` → `PreparedRuleRequest(method:'GET', url: normalizeEpisodeUrl(baseUrl, source))`，`xpath_rule_strategy.dart:81-96`），请求头见 §6.1。**不会先访问 `searchResult` 之外的任何中间页**；`chapterRoads`/`chapterResult` 直接在这一个 HTML 上解析。**【源码确认】**
- 选集 URL 的归一化：旧版 `chapterRoads` 解析出的 `href` 原样存 `Road.data`，在 `video_controller.changeEpisode` 才归一（`normalizeEpisodeUrl`）；新 main 的 `parseChapters` 在解析阶段就已 `normalizeEpisodeUrl(config.baseUrl, source)`（`xpath_rule_strategy.dart:188`），video_controller 再归一一次（幂等）。**【源码确认】**

---

## 4. 五个开关的行为差异

### 4.1 `useNativePlayer`：现在是兼容字段，历史上是「内置播放器 vs WebView 播放」

| 时期 | 行为 | 证据 |
| --- | --- | --- |
| v1.0.0（2024-05） | 编辑器已有该开关，且 `WebviewItemController` 按它分支；默认模板 `useNativePlayer: false` | tag 1.0.0 `lib/pages/plugin_editor/plugin_editor_page.dart:32`；`lib/pages/webview/webview_controller.dart:30,45`；`lib/pages/webview_desktop/webview_desktop_controller.dart:57,72` |
| v1.3.6 ~ v1.9.3（2025） | **`true`**：WebView 嗅探出真实流地址后 `unloadPage()` 并把地址交给内置播放器（media-kit `PlayerItem`）。**`false`**：不把地址交给原生播放器，而是**把 WebView 本身当播放器显示**（`IframeRedirectBridge` 触发 `isIframeLoaded=true` 后停止解析），页面由 `WebviewItem` 渲染；页面结构为 `!useNativePlayer || !isVideoSourceLoaded ? WebviewItem : PlayerItem` | tag 1.9.3 `lib/pages/video/video_page.dart:656-678`；`lib/pages/webview/webview_controller_impel/webview_controller_impel.dart:40-43, 77-86, 96-99, 113-132`；`lib/pages/video/video_controller.dart:83-85`（传 `currentPlugin.useNativePlayer`） |
| v2.0.0（2026-04） | 字段注释 `/// Deprecated (always true)`；内置播放器成为唯一路径 | tag 2.0.0 `lib/plugins/plugins.dart:18-19` |
| `82bc184e`（2026-07-04）～ main | 注释改为 `Legacy schema field retained for rule import/export compatibility.`；**没有任何运行时分支**；只在编辑器的状态保留与保存时透传（`plugin_editor_page.dart:225,338,984`） | Kazumi@main `lib/plugins/plugins.dart:31-32`；全仓 grep 仅 `plugins.dart`、`plugin_editor_page.dart`、`plugin_http_module.dart`、测试命中 |

**给 FreeTV 的结论**：新规则格式可把它当「保留字段」解析并以 `true` 为默认，但**不要赋予任何行为**；若为了兼容老规则语义而想「false＝用 WebView 当播放器」，需明确这是复刻 1.x 的历史行为，而非当前 Kazumi 行为。**【源码确认】**

### 4.2 `useWebview`、`muliSources`

- **全仓 grep（Kazumi@main）**：`muliSources` 只出现在 `lib/plugins/plugins.dart`（声明/构造/fromJson/toJson/模板）与 `lib/pages/plugin_editor/plugin_editor_page.dart`（`:223,336,982`）；`useWebview` 同样只在这两处。**tag 1.0.0 亦如此**（仅 `plugin_editor_page.dart:30-31,50-51,132-133` 出现）。**【源码确认】**
- 含义：**【未找到】**任何运行时定义或文档说明；推测是早期作者预留开关（`muliSources`≈多来源聚合/多线路，`useWebview`≈是否走 WebView 嗅探），从未接线。规则样本里也随意取值（`zakoway.json` 为 `"muliSources": false`，其余大多 `true`），进一步说明无消费方。**【规则样本】+【推测】**
- KazumiRules README 的 API Level 表也未把它们列为能力。

### 4.3 `usePost`：改变 XPath 搜索的 HTTP 方法

| 项 | `usePost=false`（默认） | `usePost=true` |
| --- | --- | --- |
| 方法/URL | `GET queryUrl`（queryUrl 已替换并编码 `@keyword`） | `POST uri.replace(query:null)`（**整个 query 被去掉**） |
| body | 无 | `uri.queryParameters`（Map<String,String>），`bodyType:'form'` → `application/x-www-form-urlencoded`（若规则未自带同名字段 content-type） |
| 其它 | — | 验证码收割页直接解析会被跳过（`rule_engine.dart:110`：`if (searchMode==api || usePost) return null`），因为 WebView 用 GET 加载搜索页，与 POST 语义不同；「在浏览器打开」仍用 GET URL |
| 章节 | 不受影响（XPath 章节永远 GET；API 章节用 `chapterApiConfig.request.method`） | 同左 |

证据：`xpath_rule_strategy.dart:50-79`；`rule_engine.dart:110,319-331`；`source_sheet.dart:104-109`。规则样本：`mandao.json`（`usePost:true`, `searchURL:"https://www.mengdao.tv/search.php?searchword=@keyword"`）。历史：v1.9.3 同样逻辑，但在 `queryBangumi` 内以 `Uri(scheme,host,path)` 重建 POST URL（丢弃 query），并带 `Content-Type: application/x-www-form-urlencoded`（tag 1.9.3 `plugins.dart:129-147`）。**【源码确认】**

### 4.4 `useLegacyParser`：改变 WebView 嗅探策略（详见 §5）

- `false`（默认）：**现代解析器** —— 注入 JS hook 嗅探 `fetch`/`XHR` 的 M3U8 响应 + 扫描 `<video>/<source>` DOM + （部分平台）原生拦截 `.m3u8`/Range 请求。
- `true`：**legacy 解析器** —— 只看页面里 `<iframe>` 的 `src`，经 `decodeVideoSource` 尝试从 URL 的查询参数里"抠"出 `.m3u8/.mp4` 地址；每秒轮询 iframe。用于 iframe 嵌套页/反调试页面在现代 hook 下失效的场景（官网文档：「简易解析：使用兼容性解析器代替现代解析器…仅在现代解析器无法从播放页获取资源时尝试启用」）。**【源码确认】+【文档确认】**
- 注意：`VideoWebviewWindowsImpl.loadUrl` 完全不使用 `useLegacyParser` 参数（Windows 走 fork 的原生嗅探，见 §5.4）。**【源码确认】**

---

## 5. 视频真实地址如何从网页/JS 中提取

### 5.1 总览

- 入口：`WebViewVideoSourceService`（`lib/services/video_source/webview_video_source_service.dart`）实现 `IVideoSourceService`。**每个 service 实例持有一个 headless WebView，按实例串行**；`resolve(episodeUrl, {required useLegacyParser, offset, timeout=15s})`；`loadUrl(episodeUrl, useLegacyParser, offset)` 后等 `onVideoURLParser.first`（`resolve` 默认 **15 秒**超时 → `VideoSourceTimeoutException`；`video_controller.dart:606-610` 未传 timeout 即用 15s）。解析完成后 `unloadPage()`（跳到 `about:blank`，不销毁 WebView）；`dispose()` 才真正销毁。**【源码确认】**
- 平台实现由 `VideoWebviewControllerFactory.getController()` 选择（`lib/webview/video/video_webview_controller.dart:122-138`）：
  - Windows → `VideoWebviewWindowsImpl`（`webview_windows` fork，`HeadlessWebview`）
  - Linux → `VideoWebviewLinuxImpl`（`webkit_webview`，headless + `WebkitUserScript`）
  - macOS/iOS → `VideoWebviewAppleImpl`（`flutter_inappwebview` `PlatformHeadlessInAppWebView`）
  - Android 且支持 document-start 脚本 → `VideoWebviewAndroidImpl`（inappwebview + `UserScript`）
  - 其他（含不支持 document-start 的 Android）→ `VideoWebviewImpl`（inappwebview + `evaluateJavascript` 兜底）
- 解析器拿到的结果经 `notifyVideoSourceResolved(url, format)` / `notifySniffedSource(url, method, body, format)` 投递为 `VideoParserEvent{url, offset, format}`；**非 GET 的播放列表**会在 `notifySniffedSource` 中被**本地化**：`M3u8Parser.absolutizeUris(body, url)` 后写到 `<temp>/kazumi_<md5>.m3u8`，把本地文件路径当 `videoUrl` 播放（因为 libmpv 无法用原 URL 重放 POST/自定义方法得到的 body）（`video_webview_controller.dart:76-95`）。这是 api 10「m3u8 enhance」的一部分。**【源码确认】**

### 5.2 现代解析器（`useLegacyParser=false`）三条并行嗅探路径

**(a) JS hook（全平台通用的核心手段）**：注入脚本改 `window.fetch`、`window.Response.prototype.text`、`XMLHttpRequest.prototype.open`，记录每个 response 的 HTTP method（`_fetchMethods` WeakMap），当读取到的响应体 `trim().startsWith("#EXTM3U")` 时回调原生桥 `VideoBridgeDebug(url, method, body)`；现代实现还会把同一套 hook 注入同源 iframe（`injectIntoIframe` + MutationObserver 监听新增 iframe）。完整脚本见 `video_webview_impl.dart:160-284`（`_onLoadStart` 注入）；Android/Apple 把同一段作为 `UserScript`（Android：`AT_DOCUMENT_START`，`video_webview_android_impl.dart:177-217`；Apple：`AT_DOCUMENT_START`、`forMainFrameOnly:false`，`video_webview_apple_impl.dart:232-272`）；Linux：`blobScript` 在 `documentStart`、`forAllFrames:true` 注入（`video_webview_linux_impl.dart:20-33, 203-244`）；Windows 不注入这层 Dart JS，而是 fork 的原生嗅探回调（§5.4）。

原生侧回调（`VideoWebviewImpl._addJavaScriptHandlers`，`video_webview_impl.dart:137-157`）：
```dart
handlerName: 'VideoBridgeDebug',
callback: (args) {
  final message = args[0].toString();
  if (message.contains('http') && !isVideoSourceLoaded) {
    ...
    notifySniffedSource(message,
        method: args.elementAtOrNull(1), body: args.elementAtOrNull(2));
  }
}
```
> 可见判据很宽：**消息含 `http` 即当作播放地址**，`method/body` 为可选参数；Android/Apple 实现相同（`video_webview_android_impl.dart:112-129`、`video_webview_apple_impl.dart:187-204`）。

**(b) DOM `<video>` 扫描 + MutationObserver**：在 `onLoadStop` 注入（或 `AT_DOCUMENT_START`/`AT_DOCUMENT_END` UserScript）：遍历已有 `video` 及 `video > source`，取 `getAttribute('src')` 需满足 `includes('http') && !startsWith('blob:') && !includes('googleads')`，随后用解析后的 `video.src`/`source.src` 绝对值回调 `VideoBridgeDebug`；同时 `MutationObserver` 观察 `childList+subtree+attributes(attributeFilter:['src'])` 持续处理新插入/改 src 的 `<video>`（`video_webview_impl.dart:286-350`；Android `:219-287`；Apple `:274-330`；Linux `videoScript` `:160-201`）。**blob: 地址会被刻意跳过**（交给 JS hook 从 response text 里找到真实 m3u8 URL）。

**(c) 每秒轮询兜底**：`_startVideoParserTimer` 每秒调 `_pollVideoSource`：现代模式再执行一遍 `querySelectorAll('video')` 的扫描；legacy 模式再扫一遍 `iframe`（`video_webview_impl.dart:392-447`）。Android/Apple/Linux 无这个 Dart 轮询定时器（Linux 靠 documentStart/End + `onWebMessageReceived`；Android/Apple 靠 UserScript 的 MutationObserver）。

**(d) 原生请求拦截（仅部分平台/实现）**：
- `VideoWebviewImpl`（inappwebview 兜底 impl）挂了 `shouldInterceptRequest`：非 legacy 且尚未拿到源时，命中 `.m3u8` 路径（`uri.path.endsWith('.m3u8')`）**或任意带 `Range: bytes=` 头的非静态资源请求**（排除 js/css/html/json/图片/字体/wasm）即认为拿到视频流，直接 `notifyVideoSourceResolved(url)`（`video_webview_impl.dart:37-52, 467-491`）。广告域名（含 googleads/googlesyndication/adtrafficquality/doubleclick）先被 `_isAdUrl` 过滤（`:41, 493-498`）。
- Android 的 `VideoWebviewAndroidImpl` 用的是 `PlatformHeadlessInAppWebViewCreationParams` 但**没有**注册 `shouldInterceptRequest`（只靠 UserScript + JS handler）；Apple 同理（`useOnLoadResource:false`，并用 `ContentBlocker` 屏蔽 `devtools-detector.js`、全部图片、googleads/googlesyndication/prestrain.html/prestrain%2Ehtml/adtrafficquality 文档；`video_webview_apple_impl.dart:36-105`）。
- Fire TV 关注点提示：`Android` 上 inappwebview 的 `shouldInterceptRequest` 在 Kazumi 的 Android 嗅探器里并未启用，**Android 完全依赖 JS hook + video 标签**（这与官网 `video-parser.md`「Android 因原生拦截限制而用 JS 实现」一致）。**【源码确认】+【文档确认】**

**(e) 所有嗅探 WebView 的共同设置**：`userAgent: getRandomUA()`（**不是规则里的 `userAgent`**）、`mediaPlaybackRequiresUserGesture: true`、`upgradeKnownHostsToHTTPS: false`、`mixedContentMode: MIXED_CONTENT_COMPATIBILITY_MODE`；Android 额外 `blockNetworkImage:true`、`loadsImagesAutomatically:false`、`cacheEnabled:false`、`safeBrowsingEnabled:false`；Windows `setPopupWindowPolicy(deny)`；代理按设置注入（Android `PROXY_OVERRIDE`、Linux/Windows 启动参数）。**【源码确认】**

### 5.3 legacy 解析器（`useLegacyParser=true`）

- 原生桥换成 `JSBridgeDebug`；注入脚本只做一件事：遍历 `document.getElementsByTagName('iframe')` 取 `getAttribute('src')` 发给 `JSBridgeDebug`，并用 `MutationObserver` 监听新增/改 `src` 的 iframe；每秒轮询再扫一遍（`video_webview_impl.dart:352-387, 407-419`；Android `:136-174`；Apple `:211-229`；Linux `iframeScript` `:149-158` 在 documentEnd 发 `iframeMessage:`）。
- 原生侧处理（`video_webview_impl.dart:108-136`，Android/Apple 同构）：消息满足 `（含 'http' 或 以 '//' 开头）` 且不含 `googleads / googlesyndication.com / prestrain.html / prestrain%2Ehtml / adtrafficquality` → `Uri.encodeFull(message)` 后比较 `decodeVideoSource(encoded) != encoded`；**只有能"解"出媒体地址才认为成功**。
- `decodeVideoSource`（`lib/utils/media.dart:6-25`）：`Uri.decodeFull` 后解析查询参数，若某个参数值匹配 `(http[s]?://.*?\.m3u8)|(http[s]?://.*?\.mp4)`（忽略大小写），就取该值；否则原样返回（编码后）。**即：legacy 模式把 iframe 的 `src` 当作"包裹层 URL"，从它的 query 参数里提取真实 m3u8/mp4。** 若 iframe src 本身就是媒体直链（无 query 包裹），`decodeVideoSource(src)==src`，legacy 模式反而不会命中——这是它「简易/兼容」语义的边界（源码如此）。**【源码确认】**
- Linux 的 `iframeMessage:` 分支**只有 `useLegacyParser` 为真时才触发解析**（`video_webview_linux_impl.dart:106-129`）；Windows 实现不使用该参数。

### 5.4 各平台差异补充

- **Windows**（`video_webview_windows_impl.dart:55-86`）：监听 fork 提供的 `headlessWebview.onM3USourceLoaded`（`data['url','method','responseBody']` → `notifySniffedSource(..., format: hls)`）与 `onVideoSourceLoaded`（`data['url']` → `notifyVideoSourceResolved`）；`loadUrl` 里每次重置 `isIframeLoaded/isVideoSourceLoaded` 并重新订阅；卸载用 `executeScript("window.location.href='about:blank'")` 绕过 fork 无 unload API 的问题。**`useLegacyParser` 参数被忽略**；也**没有**给 Windows 注入 Dart 侧 JS hook（嗅探在 fork 的 C++ 层，Kazumi 仓库内看不到实现细节）。
- **Linux**（`video_webview_linux_impl.dart`）：`WebkitWindow.create(headless:true, proxy:…, userScripts:[blobScript(documentStart, forAllFrames), iframeScript(documentEnd, forAllFrames), videoScript(documentEnd, forAllFrames)])`；`addOnWebMessageReceivedCallback` 解析四类前缀消息：`playlistMessage:`（JSON `{url, method, body}` → `notifySniffedSource`）、`iframeMessage:`（仅 legacy 解码）、`videoMessage:`（→ `notifyVideoSourceResolved`）。
- **Android**：`VideoWebviewAndroidImpl` 要求 `WebViewFeatureService.isDocumentStartScriptSupported`，否则退化为 `VideoWebviewImpl`（`video_webview_controller.dart:133-137`）。
- 下载链路（`lib/pages/download/download_controller.dart:591` 附近）复用同一个 `WebViewVideoSourceService.resolve(... useLegacyParser: plugin.useLegacyParser ...)` 来解析媒体地址，再交给 `DownloadManager` 的 m3u8 下载器（§7.2）。

### 5.5 嗅探结果到播放

`VideoSource{url, offset, format}` → `PlaybackInitParams(videoUrl: source.url, videoSourceFormat: source.format, httpHeaders: {UA, referer?}, adBlockerEnabled, pageUrl: resolvedEpisode.pageUrl, referer: plugin.referer, …)`（`video_controller.dart:622-648`）→ `playerController.init` → `PlayerPlaybackController.createVideoController(httpHeaders, adBlockerEnabled, …)` 创建 media-kit `Player(PlayerConfiguration(bufferSize, osc:false, logLevel, adBlocker: adBlockerEnabled))`（`player_playback_controller.dart:297-306`）。`format` 是嗅探阶段确认的格式提示（如 `VideoSourceFormat.hls`），影响播放器侧处理。

---

## 6. 请求头构造（referer / User-Agent / Cookie）与 antiCrawler

### 6.1 规则 HTTP 请求（搜索 + 选集）的请求头

唯一执行器 `_DefaultRuleRequestExecutor.execute`（`lib/services/plugin/rule_engine.dart:294-340`）+ `PluginSiteClient._headers`（`lib/request/clients/plugin_site_client.dart:37-44`）。

最终请求头的组装顺序（后者覆盖前者同名键）：

1. `PluginSiteClient._headers` 打底：`user-agent: getRandomUA()`、`Accept-Language: getRandomAcceptedLanguage()`、`Connection: keep-alive`（`plugin_site_client.dart:37-43`）。
2. `_DefaultRuleRequestExecutor` 的 map（已对 `request.headers` 的 key `toLowerCase()`，注释说明是为了让规则自带的 `User-Agent` 能覆盖默认值而不是发出两个冲突头，`rule_engine.dart:307-313`）：
   - `referer: '${config.baseUrl}/'`（**永远是 baseURL + 斜杠**，不是 `plugin.referer`）
   - `cookie: <cookieHeader>`（仅当 `request.includeCookies` 为真且该 URL 有已保存 Cookie）
   - 规则/API 配置自带的 `headers`（小写化；API 的 headers 经模板渲染）
   - `user-agent: verifiedUserAgent`（仅当本次带出了 Cookie 且曾记录过验证时 WebView 的 UA——注释：clearance cookie 与签发它的 UA 绑定，必须用验证时的 UA，`rule_engine.dart:314-317`）
3. POST 且 `bodyType=json/form` 时 `putIfAbsent('content-type', …)`（`:319-331`）。
4. `queryParameters: request.query`、`data: method=='POST' ? request.body : null`。

**`includeCookies` 语义（`rule_engine_models.dart:107-109` 注释 + 策略代码）**：
- XPath 搜索：`true`（`xpath_rule_strategy.dart:69,77`）；API（搜索与选集）：`true`（`api_rule_strategy.dart:136`）；
- **XPath 选集：`false`**（`xpath_rule_strategy.dart:95` 只构造 `method/url`，注释「XPath chapter requests historically go out without stored cookies; only search requests attach them」）——即**验证 Cookie 不会带到详情页请求上**，这是故意的历史行为（FreeTV 若想改进需标注为「有意偏离」）。**【源码确认】**

**UA 结论**：搜索/选集请求**恒为随机 UA**（除非 API 规则在 `request.headers` 里写死 `user-agent`，或该规则完成了验证码流程并被带 Cookie 时被替换为验证 UA）；`plugin.userAgent` 不参与。**【源码确认】**

**`dio` 层**：`PluginSiteClient.requestText` 用 `DioFactory.pluginDio`（默认头同样随机 UA/Accept-Language；`validateStatus: 2xx` 才算成功，非 2xx 抛 `NetworkErrorMapper.mapException(e)` → `NetworkException`），`responseType: ResponseType.plain`（`plugin_site_client.dart:19-34`、`dio_factory.dart:33-39, 72-81`）。**【源码确认】**

### 6.2 播放器 / 下载器请求头

`Plugin.buildHttpHeaders()`（`lib/plugins/plugins.dart:262-268`）：

```dart
return {
  'user-agent': userAgent.isEmpty ? getRandomUA() : userAgent,
  if (referer.isNotEmpty) 'referer': referer,
};
```
- 在线播放：`PlaybackInitParams.httpHeaders` 直接内联同样的 `{user-agent, referer?}`（`video_controller.dart:633-639`），并另传 `referer: currentPlugin.referer`（`PlaybackInitParams.referer` 供外部播放器/UI 展示等，`player_controller.dart:189, player_item_panel.dart:921`）。
- 下载：`download_controller.dart:642,823,943` 均用 `plugin.buildHttpHeaders()`。

### 6.3 `antiCrawlerConfig`：验证页检测、三种验证方式与 Cookie 闭环

**（1）验证页检测（XPath 搜索响应）** —— `XPathRuleStrategy.detectsCaptchaChallenge(raw, config, {htmlElement})`（`xpath_rule_strategy.dart:219-267`）：
- `enabled==false` → 直接 `false`。
- 若 `captchaDetectValue.trim()` 非空，按 `captchaDetectType`：
  - `text`(2)：`raw.contains(value)`；
  - `regex`(3)：`RegExp(value, caseSensitive:false, dotAll:true).hasMatch(raw)`，正则语法错误按「未检测到」处理；
  - `xpath`(1) 或其它：`root.queryXPath(value).node != null`。
- 否则回退：`captchaImage` 或 `captchaButton` 任一 XPath 命中即视为验证页。
- 调用位置：`parseSearch` 开头（HTTP 2xx 的响应，`:102-109`）；**HTTP 非 2xx 的响应**（常见 403/429/503）不进入 parseSearch，由 `RuleEngine._isCaptchaChallengeResponse`（`rule_engine.dart:216-262`）补判：条件为 `searchMode==xpath && antiCrawlerConfig.enabled && cause is NetworkException(type==badResponse) && rawError is DioException`；先看响应头 `cf-mitigated: challenge`（Cloudflare 质询，云托管挑战常带空 body 也能判）；否则取 `response.data` 字符串再复用 `detectsCaptchaChallenge`。命中 → `CaptchaRequiredException`。
- **仅 XPath 搜索路径**会触发：API 模式、章节解析都**不会**进入验证码流程（`rule_engine.dart:220-223`；单测 `test/rule_engine_test.dart:162-179, 271-292`：`chapter parsing never triggers the search captcha flow`、`API search does not turn a failed challenge response into captcha flow`）。

**（2）验证流程** —— `lib/services/plugin/captcha_verification_service.dart` + `lib/pages/info/source_captcha_flow.dart` + `lib/webview/captcha/`：
- WebView 加载 `searchURL.replaceAll('@keyword', Uri.encodeQueryComponent(keyword))`（GET），同样编码规则与搜索一致（`source_captcha_flow.dart:27-28`）。
- 三种类型：
  1. `imageCaptcha`(1)：WebView JS 定位 `captchaImage` XPath 的 `<img>`，画到 canvas 上 `toDataURL('image/png')` 回传（Windows 实现 `captcha_webview_windows_impl.dart:168-169`），UI 显示图片让用户输入；提交时 `submitCaptchaInteract(code, inputXpath, buttonXpath)` 在页面里填 input 并点 button；之后以「验证码图片元素消失(`onCaptchaDisappeared`)」作为通过信号。
  2. `autoClickButton`(2)：`loadPageForButtonClick(url, buttonXpath)` 检测到按钮自动点击；通过信号同为 `onCaptchaDisappeared`（或页面跳转）。
  3. `customJavaScript`(3)：`loadPageForCustomScript(url, script)` 注入规则脚本；脚本里用 `window.KazumiCaptcha.log/done/fail` 接口，`KazumiCaptcha.done()` 或返回 true 视为通过（`captcha_webview_windows_impl.dart:284-310`）。
- **通过后的收尾**（`CaptchaVerificationService._saveCookiesAndUnload`，`:218-252`）：先轮询 10×300ms 收割当前页面 HTML（`getPageHtml()`，超时返回空串）；读取 `document.cookie` 字符串 + `navigator.userAgent`；`PluginCookieManager.instance.saveFromWebView(pluginName, pageUrl, cookieString, userAgent: ua)`；`unloadPage()`；把 HTML 交给 `_showVerifiedResult`：**若 `searchMode==xpath && !usePost` 且 HTML 能解析出结果，直接用这份 HTML 作为搜索结果（跳过第二次网络请求）**，否则重新发起搜索（`source_sheet.dart:90-100`、`rule_engine.dart:103-128`）。
- **Cookie 存储**：`PluginCookieManager` 每规则一个**内存** `CookieJar`；`saveFromWebView` 按 `;` 拆 `name=value`，domain=页面 host、path=`/`；同时记录该插件验证时的 UA。**文档明说「Cookie 仅在当前 App 会话内有效，重启后需重新验证」**（`lib/services/plugin/plugin_cookie_manager.dart:1-73` 类注释）。**【源码确认】**
- 用户取消验证时也会把当前 Cookie 存下来（`cancelAndSave`，`captcha_verification_service.dart:194-208`），下次重试可能直接过。
- 状态机：搜索时捕获 `CaptchaRequiredException` → `PluginSearchService` 置 `PluginSearchStatus.captcha`（`plugin_search_service.dart:97-105`）；UI：状态文案「需要验证」，附「进行验证」按钮（`source_sheet_view.dart:24-29, 294-296, 440-445`）。

---

## 7. HLS 广告过滤（API level 5 引入）的机制

### 7.1 版本与开关

- KazumiRules README 的能力表：「HLS Ad Filtering — Available from API Level 5 and above」。提交 `9d84fbd7`（2025-12-11，`feat: add HLS ad filter support (#1557)`）说明：`Upgrade plugin API level from 4 to 5` / `Add adBlocker field to Plugin class for rule-level control` / `Add forceAdBlocker setting in player settings for global override` / `Integrate adBlocker parameter with media_kit PlayerConfiguration`；patch 确认 `apiLevel 4→5`。**【源码确认】+【文档确认】**
- 规则级 `adBlocker`（默认 false）+ 设置项 `forceAdBlocker`（`SettingsKeys.forceAdBlocker`）做全局强制；最终 `adBlockerEnabled = forceAdBlocker || plugin.adBlocker`（`video_controller.dart:619-620,640`；下载 `download_controller.dart:643-644,824-825,944-945`）。离线本地播放恒为 `false`（`video_controller.dart:523`）。**【源码确认】**
- 规则样本：`Fantuan.json`（`api:"5"`, `"adBlocker": true`）、`mutefun.json`（`api:"9"`, `"adBlocker": true`）。**【规则样本】**

### 7.2 在线播放路径：交给 libmpv/FFmpeg 的 `hls_ad_filter`

- Kazumi 把 `adBlockerEnabled` 传给 `PlayerPlaybackController.createVideoController` → `Player(configuration: PlayerConfiguration(…, adBlocker: adBlockerEnabled))`（`player_playback_controller.dart:297-306`）。
- 在 Predidit 的 media-kit fork 中：`PlayerConfiguration.adBlocker` 文档为「Enables HLS ad filtering via `hls_ad_filter`… When set to `true`, `hls_ad_filter=1` is passed to disable ads」（`media-kit/lib/src/player/platform_player.dart:526-530,557`）；NativePlayer 初始化时把它拼进 lavf 解复用器选项：
  ```dart
  'demuxer-lavf-o': [
    'seg_max_retry=5', 'strict=experimental', 'allowed_extensions=ALL',
    'hls_ad_filter=${configuration.adBlocker ? 1 : 0}', …
  ].join(',')
  ```
  （`media-kit/lib/src/player/native/player/real.dart:2163-2172`）。**【源码确认】**
- **`hls_ad_filter` 本身的算法不在 Kazumi 仓库内**；它是 Predidit 编译的 libmpv/FFmpeg 侧的 HLS demuxer 补丁（Kazumi 只负责把 mpv 选项传下去）。**【未找到】**（未继续追 `libmpv-*-build` / `avbuild` 的补丁源码；如需精确算法需另查 `avbuild`/FFmpeg 补丁）。

### 7.3 下载路径：Dart 侧 `M3u8AdFilter` 复刻（可完整读到）

`lib/services/download/download_manager.dart:521-524,650-652` 在下载 m3u8 时：
```dart
List<M3u8Segment> segments = resolvedPlaylist.segments;
if (adBlockerEnabled) {
  segments = M3u8AdFilter.filterAds(segments);
}
```
`M3u8AdFilter.filterAds`（`lib/utils/m3u8_ad_filter.dart:6-73`，类注释「Mimics FFmpeg hls_ad_filter behavior using discontinuity groups」）：

1. 片段的分组键是 `M3u8Segment.discontinuityGroup`：`M3u8Parser.parseMediaPlaylist` 初始 0，每遇到一行 `#EXT-X-DISCONTINUITY` 自增 1（`lib/utils/m3u8_parser.dart:159,175-176,184-188`）。
2. 按 `discontinuityGroup` 分组；**组数 ≤1 → 判定无广告**，原样返回。
3. 算每组总时长；**最长的一组视为正片基准**（`maxDuration`）。
4. 对每个非最长组：命中以下任一 → 标为广告组：
   - 组时长 `< maxDuration * 0.3`（不到正片 30%）；
   - 组是排序后的第一组或最后一组，且组时长 `< 30s`；
   - 组时长 `< 10s`（「几乎肯定是广告」）。
5. 删除广告组所有片段；`calculateTargetDuration` 改用剩余片段的最大时长作为 `#EXT-X-TARGETDURATION`，再 `M3u8Parser.buildLocalM3u8` 生成本地播放列表（`download_manager.dart:650-658`）。

**要点**：这是一套**纯启发式**（按 `#EXT-X-DISCONTINUITY` 分组 + 时长阈值），只对「广告片段被 discontinuity 切出来且明显偏短」的源有效；它不解析 `#EXT-X-CUE`/`#EXT-X-AD` 标记，也不会删除与正片同组内的中途插播广告。播放路径（libmpv 的 `hls_ad_filter`）与此复刻算法是否逐条一致：**【推测】** 一致（注释称模仿），但 FFmpeg 补丁源码未读，属于部分未验证。

---

## 8. 规则/引擎已知限制

### 8.1 XPath 语法与引擎限制（`xpath_selector` 3.0.2 + `xpath_selector_html_parser` + Kazumi 策略层）

| 限制 | 说明 / 证据 |
| --- | --- |
| 顶层/每段选择器必须以 `//` 或 `/` 开头 | 库 `parser.dart:24-34`：非 `//`、`/` 开头抛 `FormatException("'…' is not a valid xpath query string")`；README FAQ 也写「目前只支持以 `//` 开头的选择器」。Kazumi 的 `_runSelector` 会把它包成 `XPathRuleFormatException(invalidSelector)`。**但** `parseSelectGroup` 用正则 `xpathGroup.allMatches` **扫描式提取**合法片段、跳过无法识别的字符（`parser.dart:7-19`，`reg.dart:24-25`）——这导致两个实践后果：① 相对写法 `.//a[...]` 的 `.` 被跳过，实际等价于在当前节点上跑 `//a[...]`（descendant-or-self）——**碰巧可用**（规则样本 `moonci.json` `chapterResult: ".//a[contains(@href, '/play/')]"` 即此写法）；② 顶层 `.`（`mutefun.json` 的 `searchResult: "."`）正则无任何匹配 → 选择器列表为空 → `execute` 不做任何筛选直接返回根节点自身，从而「取当前节点」。**其他非 `//` 前缀（如 `./div`）会产生非法片段并抛错。** |
| `//` 的实际语义是 `descendant-or-self` | `execute.dart:74-75` 用 `descentOrSelf(node)`（`dom_selector.dart:48-51` 含节点自身）；单 `/` 是 `self`（只看当前节点） |
| 支持的轴 | `ancestor`、`ancestor-or-self`、`child`、`descendant`、`descendant-or-self`、`following`、`following-sibling`、`parent`、`preceding-sibling`、`self`、`attribute`；`createAxis` 对未知轴抛 `FormatException('not support axis')`（`selector.dart`）；**不支持 `preceding`、`namespace`**；`::` 最多出现一次（`parser.dart:42-46` `Not support multiple axis`）。`..`=parent、`.`=self 仅在正则能匹配时生效（`parser.dart:61-67, 89-108`） |
| 谓语谓词（predicate）子集 | `execute.dart:145-182`：支持 `[n]`、`[last()]`、`[last()-k]`、`[position() < 3]` 这类位置谓词（``< <= > >=` 仅比较，**不支持 `position() = 2`**）；比较：`@attr='v'`、`!=`，以及该库扩展运算符 `~=`（按空格分词包含）、`*=`（子串）、`^=`（前缀）、`$=`（后缀）、` |= `（`op.dart:39-55`）；函数：`contains(f, 'v')`、`starts-with(f, 'v')`、`ends-with(f, 'v')`，可选 `not(...)` 包裹；`childName <op> 数字`（取第一个同名子元素文本转 int 比较）；`and`/`or` 组合（先被替换成 `&&`/`||` 交给 `expressions` 包求值，`:152-163, 249-252`）。**字符串值必须带引号**（`['"]…['"]`），`[@id=123]` 不支持；未识别谓词抛 `UnsupportedError('Unsupported predicate: …')`（`:210, 283`） |
| 函数谓词的细节坑 | `functionPredicate` 要求函数名 `[\w-]{4,}`（≥4 字符）且**恰好两个参数**、第二个是带引号字符串（`reg.dart:19-21`）；第一个参数会被 `toLowerCase()` 后交给 `elementFunction`（`execute.dart:324-343`）：支持 `@attr`（→ `attributes[attr]`，**属性名被小写化**）、`text()`、`string()`（→ 节点文本）、`name()`、`local-name()` 等。因此 `contains(., 'x')`（param1 为 `.`）会走 `elementFunction` 的 `default: throw UnsupportedError('Unsupported function: .')`；`contains(text(), 'x')` 可用。`functionPredicate` 与 `predicateEqual` 的匹配顺序：`contains()/starts-with()/ends-with()` 且函数名≥4 时优先命中 `functionPredicate`；`text()`(4 字符，但格式是 `text()='v'` 没有逗号) 走 `predicateEqual` |
| 节点测试 | 仅元素名/`*`/`node()`（`execute.dart:137-140`）；不支持 `text()` 作为独立步骤取文本节点（不提供字符串结果）；`//@attr` 的「取属性值」在 `queryXPath().attrs` 里（`parser.dart:139-169`），但 **Kazumi 的规则引擎不读 `attrs`**，只读 `.nodes/.node` → **规则无法直接输出属性字符串** |
| 联合 `|` | `parseSelectGroup` 按 `|` 拆成多组分别执行再合并去重（`parser.dart:7-19`；`builder.dart:41-56`）。规则样本 `xzh.json` 的 `chapterResult` 用了 `//button/ancestor::html//link[@rel='canonical'] | //a`。注意 `|` 是**裸字符串切分**，谓词字符串值里若含 `|` 会被误切（推测，源码直接 `xpath.split('\|')`） |
| HTML 解析 | `html` 包 `parse(raw).documentElement`（`xpath_selector_html_parser/lib/src/ext.dart`）；解析不出 `documentElement` → `XPathRuleFormatException(invalidDocument)`（`xpath_rule_strategy.dart:269-288`）。HTML 自动纠错（`html` 包行为）；无 JS 执行（纯静态 HTML 解析） |
| 引擎侧限制 | ① 搜索名/链接**只能是文本 + `href`**（§2.1）；② 线路名合成，无选择器；③ `searchList` 无命中 → `NoResultException`；`searchName`/`searchResult`/`chapterRoads`/`chapterResult` **遇到空选择器或非法 XPath 直接整次失败**（`XPathRuleFormatException` 在条目循环里被 `rethrow`，`:140-141, 207-208`），而「语法合法但没命中/缺 href」是**逐条跳过并记 diagnostic**（日志 `Plugin: <name> search skipped N node(s): …`，`rule_engine.dart:266-277`）；④ XPath 规则**没有任何自定义请求头/请求体/编码配置**（只有 `searchURL`、`usePost`、`referer` 历史字段是播放器用、`baseURL` 生成的 referer），也**没有 Cookie 的显式配置项**（仅验证码流程产生的内存 Cookie 且只用于搜索）；⑤ 无响应编码处理（依赖 Dio 对 charset 的默认处理）；⑥ `searchName` 的 `.text` 是**后代文本拼接**（`XPathNode.text`），嵌套标签的文本会连在一起。 |

### 8.2 API 规则限制

- 仅 `GET`/`POST`；`bodyType` 仅 `none/json/form`；仅 `nested`/`delimited` 两种响应形态。
- JSONPath 是**受限子集**（§2.4）：无 `..`、无过滤、无切片、无函数；必须 `$` 开头；非法表达式 → `ApiRuleFormatException`（最终被包成 `SearchErrorException`/`ChapterErrorException`）。
- 模板变量：`@name` 前不能紧邻 `[A-Za-z0-9_]`；变量缺失抛 `缺少模板变量 @X`；**没有算术/条件语法**（源码注释：`The template language has no arithmetic, so both 0-based and 1-based indices must be provided`，`api_rule_strategy.dart:419-421`）；模板单遍替换。
- `sourceTemplate` 非空必须含 `@source`，只替换 `@source` 一个变量（不渲染其它 `@var`）。
- 章节响应变量（`variables`）**任一未命中即整次失败**（不是跳过）。
- `nested` 形态要求 `episodesPath`/`episodeNamePath` 合法且非空；`episodeUrlPath` 空时必须提供 `episodePage`；`episodePage!=null` 时 `url` 不能为空。
- 若某条剧集解析出 `pageUrl` 为空 → 记诊断跳过该集；整条线路无有效集 → 跳过该线路；全空 → `ChapterErrorException`。
- API 模式不会进入验证码流程；`usePost` 不作用于 API 请求（方法由 `request.method` 决定）；`chapterMode=api` 时 `chapterRoads/chapterResult` 可为空字符串（规则样本 `moonci/giriGiriLove/cyfz` 都是如此）。

### 8.3 其它引擎级限制 / 设计事实

- 规则请求 **同一个 plugin 的搜索/选集共用同一套 `RuleEngine` 静态实例**（`plugins.dart:20`），无并发限流；搜索由 `PluginSearchService` 用 `Future.wait` 并发跑所有规则（`plugin_search_service.dart:59-71`）。
- 规则导入/持久化的白名单序列化会**丢弃未知字段**（如 `deprecated`）（§1.2 末）。
- 非 GET 播放列表的本地化文件名按 body md5 命名、写临时目录；重放依赖该文件（§5.1）。
- `VideoWebviewWindowsImpl` 不使用 `useLegacyParser`（§5.4）。
- `apiLevel` 只增不减：每次改动运行时能力就 bump；老客户端下载新规则时 `requiresNewerClient` 拦截（`plugin_import_parser.dart:168-170`；目录更新 `plugins_controller.dart:409-414`）。

---

## 9. 错误处理（如何区分、如何呈现）

### 9.1 异常类型（`lib/services/plugin/rule_engine_models.dart:9-49`）

| 异常 | 触发 | 备注 |
| --- | --- | --- |
| `CaptchaRequiredException(pluginName)` | XPath 搜索响应 / 失败响应被判定为验证页，且 antiCrawler 启用（§6.3） | 只由 XPath 搜索抛出；`tryParseHarvestedSearch` 不会抛 |
| `NoResultException(pluginName)` | 搜索**请求成功且解析完成**，但 `items` 为空（`rule_engine.dart:74-76`） | 与「网络/解析失败」严格分开 |
| `SearchErrorException(pluginName, {cause})` | 搜索请求准备失败（如 `搜索 URL 无效: …`、URL 模板/JSONPath 校验失败）、HTTP 请求失败（非 2xx/超时/断网，`NetworkException` 等）、响应解析失败（`XPathRuleFormatException` / `ApiRuleFormatException` / JSON 解码失败） | `cause` 保留原始错误；取消（`NetworkExceptionType.cancel`）**原样透传不包装**（`rule_engine.dart:92,197,203-206`；单测 `rule_engine_test.dart:294-312`） |
| `ChapterErrorException(pluginName, {cause})` | 选集 URL 无效、选集请求失败、选集解析异常、**解析后 `roads` 为空**（`rule_engine.dart:165-167`） | 章节解析**永不**触发验证码流程 |
| `XPathRuleFormatException{kind: invalidUrl/invalidDocument/invalidSelector, field, expression, cause}` | 搜索/章节 URL 非法、HTML 无根、某字段选择器为空/非法 | `field` 枚举 `searchList/searchName/searchResult/chapterRoads/chapterResult/captcha*`（`xpath_rule_strategy.dart:10-45, 290-328`）；消息中文：`搜索结果列表 XPath 不能为空` / `条目链接 XPath 无效: …` 等 |
| `ApiRuleFormatException(message)` | method 非法、URL 空/非法、JSONPath 不支持、模板变量缺失、`sourceTemplate` 缺 `@source`、`delimited` 分隔符为空、`variables` 未匹配、`episodePage` 配置不完整、响应非 JSON | 消息直接展示在规则测试页/日志（`api_rule_strategy.dart:10-17`） |
| `VideoSourceTimeoutException` / `VideoSourceCancelledException` / `VideoSourceNotFoundException` | 嗅探 15s 超时、被新的选集请求取消、解析器未找到（接口定义存在，具体抛出见平台实现） | `video_source_service.dart:40-66` |
| `FormatException`（导入/目录） | 非 JSON、JSON 根不是对象/数组、`name` 空、`requiresNewerClient`、`api` 非数字等 | 见 9.4 |

### 9.2 引擎层的区分逻辑（`rule_engine.dart`）

- `search`：准备请求异常 → `SearchErrorException`；执行请求异常 → 若 `_isCaptchaChallengeResponse` 命中 → `CaptchaRequiredException`，否则 `SearchErrorException`；解析成功但 0 条 → `NoResultException`；解析异常 → `SearchErrorException`（`CaptchaRequired/NoResult` 原样 rethrow）。诊断（跳过节点）只打日志不失败（`:266-277`）。
- `queryChapters`：任何阶段异常 → `ChapterErrorException`；空线路 → `ChapterErrorException`。
- **`Plugin.queryBangumi` 的兼容行为**（`plugins.dart:234-249`）：捕获 `SearchErrorException`，`shouldRethrow=false` 时**吞掉并返回空列表**（旧调用方兼容）；`CaptchaRequiredException`、`NoResultException` 永远 rethrow。`PluginSearchService` 用 `shouldRethrow:true` 调（`plugin_search_service.dart:79-83`）。
- 日志：`KazumiLogger().w('Plugin: <name> <phase> failed', error, stackTrace)`；诊断 `Plugin: <name> search skipped N node(s): …`（`rule_engine.dart:279-291, 266-277`）。

### 9.3 呈现（UI / 调用方）

| 场景 | 呈现 | 证据 |
| --- | --- | --- |
| 搜索：进行中 / 成功 / 无结果 / 失败 / 需要验证 | `PluginSearchStatus{pending, success, error, noResult, captcha}` → 分组状态文案「检索中…」/「N 个结果」或「无结果」/「无结果」/「检索失败」/「需要验证」；「检索失败」附「可以重试，或打开网站检查是否可用。」+「重试」按钮；「需要验证」附「完成网站验证后继续检索。」+「进行验证」按钮 | `lib/modules/search/plugin_search_module.dart:3`；`plugin_search_service.dart:97-117`；`lib/pages/info/source_sheet_view.dart:24-29, 276-298, 440-449` |
| 搜索结果可能有重复 `src` | 来源面板按插件分组，组内按 `src` 去重（`seen.add(result.src)`） | `source_sheet.dart:191-203` |
| 点击结果后获取线路失败/空 | `ChapterErrorException` → Toast「未能获取播放列表，请重试或选择其他结果」，不跳转 | `source_sheet.dart:121-148` |
| 规则测试页 | 显示 `rawResponse`、解析结果、`matchedFragments`（高亮片段）、`diagnostics`（诊断数组）、`errorMsg` | `lib/pages/plugin_editor/plugin_test_page.dart:38-59, 115-140+` |
| 视频页：选集不存在/离线未下载 | `_failLoading('集数解析失败')` / `'该集数未下载'` | `video_controller.dart:449-455, 482-498` |
| 视频解析：超时 | `VideoSourceTimeoutException` → `'视频解析超时，请重试'` | `video_controller.dart:660-664` |
| 视频解析：其它异常 | `'视频解析失败：${e.toString()}'` | `video_controller.dart:667-672` |
| 播放/嗅探取消（切集/离开） | 静默（`VideoSourceCancelledException` 只记 info 日志） | `video_controller.dart:665-666` |
| 规则导入失败 | `PluginImportParser` 返回 `failures` 列表（如 `导入内容为空`、`未找到有效的 JSON 或 kazumi:// 规则链接`、`第 i 条：<错误>`、`第 i 条：规则名称不能为空`、`第 i 条：规则需要更高版本客户端`），按条收集不整体失败 | `plugin_import_parser.dart:28-175` |
| 规则目录/更新失败 | 目录拉取失败 → 记日志 rethrow；目录项无效跳过并记 `skipped N invalid rule catalog item(s)`；全空抛 `Rule catalog contains no valid items`；更新时：下载失败 / name 不匹配 / API level 非法 → `failed`，`requiresNewerClient` → 单独计数，不比本地新 → `notNewer` | `plugin_catalog_api.dart:14-46`；`plugins_controller.dart:273-298, 378-435, 445-494` |

### 9.4 「规则解析失败」的三层含义（票面特别区分）

1. **规则 JSON 本身格式错误**（导入/目录加载期）：`PluginImportParser`/`PluginCatalogApi` 的 `try/catch` 按条报告失败原因；不会带病入库。
2. **规则字段在运行时无法执行**（选择器非法/为空、JSONPath 非法、URL 模板缺变量、URL 不是绝对地址）：`XPathRuleFormatException` / `ApiRuleFormatException` → 被包进 `SearchErrorException` 或 `ChapterErrorException` → 搜索状态「检索失败」/ Toast「未能获取播放列表…」；规则测试页能看到具体中文错误与 `field`。
3. **规则合法但对方站点变了**（选择器 0 命中、首条缺 href、整页结构变化）：搜索 0 条 → `NoResultException` → 「无结果」；部分条目解析不了 → 跳过并写诊断日志，不报错；选集 0 条 → `ChapterErrorException` → 「未能获取播放列表…」。**两者在 UI 上可区分（「无结果」vs「检索失败」），日志里另有 diagnostics。**

---

## 10. 未找到 / 未覆盖 / 需进一步核实

| 项 | 状态 | 说明 |
| --- | --- | --- |
| FFmpeg/libmpv 侧 `hls_ad_filter` 的精确算法 | **【未找到】** | Kazumi/media-kit 只传 `hls_ad_filter=1`；实现在 Predidit 编译的 FFmpeg/libmpv（可能在其 `avbuild`/`libmpv-*-build` 仓库的补丁里），本次未追。下载侧 `M3u8AdFilter` 是可读的 Dart 复刻（§7.3）。 |
| `WindowsHeadlessWebview` 的原生嗅探实现（`onM3USourceLoaded` / `onVideoSourceLoaded`） | **【未找到】** | 在 fork `Predidit/flutter-webview-windows` 的 C++ 层，不在 Kazumi 仓库；本次只确认了 Dart 侧监听接口（`video_webview_windows_impl.dart:55-85`）。 |
| `muliSources`、`useWebview` 的原始设计意图 | **【未找到】** | v1.0.0 与 main 的源码都只有持久化、无消费方；规则开发文档未提；规则仓库 README 未提。只能从命名推测。 |
| `deprecated` 字段的处理方 | **【推测】** | Kazumi 源码不读；规则仓库的 `index.json` 只收录 14 条非 deprecated 规则、README「Available Rules」同；推测由规则仓库维护者/CI 用它排除旧规则。未读 KazumiRules 的 `.github` 工作流。 |
| 规则仓库 `api` 级别 6、7 的确切能力边界 | **部分** | 确认存在 `api:"6"`（`xfdm.json`）与 `api:"7"`（`LMM.json`）规则、以及 captcha 两次相关提交；未逐级核对 6/7 各自引入点（对 FreeTV 新格式意义不大：main 已是 8/9/10 的混合模式）。 |
| 历史 `useNativePlayer=false` 在移动端/桌面端的具体播放体验差异 | **部分** | 确认 1.9.3 的 widget 选择分支（`WebviewItem` vs `PlayerItem`）；未逐个平台展开 WebView 播放页的细节。 |
| `usePost` 时 `Uri.queryParameters` 对重复键/空值/特殊字符再编码的边界 | **【推测】** | 源码是 `Uri.queryParameters`（同名键后者覆盖）再作为 Map 交给 Dio form 编码；未实测重复参数。 |

---

## 附：对 FreeTV 规则格式/引擎规格的要点提炼（**推论**，非 Kazumi 源码事实）

> 以下为调研人对事实的归纳，供决策票讨论；每条都可由上文“源码确认”项回溯。

1. **输入格式**：建议沿用的最小公共子集 = `api/type/name/version + muliSources/useWebview/useNativePlayer（兼容占位，不执行）+ usePost/useLegacyParser/adBlocker/userAgent/baseURL/searchURL/searchList/searchName/searchResult/chapterRoads/chapterResult/referer + searchMode/chapterMode/searchApiConfig/chapterApiConfig/antiCrawlerConfig`；`deprecated` 不进入执行模型（可作为元数据忽略）。
2. **XPath 语义**：引擎只需两种取值：`text`（后代文本拼接）+ `attributes['href']`；`searchName` 取文本、`searchResult`/`chapterResult` 取 href；`chapterResult` 的集名取文本去空白。XPath 实现要覆盖 `//`、`/`、`.`、轴 `ancestor(-or-self)/child/descendant(-or-self)/following(-sibling)/parent/preceding-sibling/self/attribute`、谓词 `[n]/[last()]/[last()-k]/[position() 比较]`、`@a='v'`/`!=`/`~=`/`*=`/`^=`/`$=`、`contains/starts-with/ends-with` + `not()`、`and/or`、`|`；并明确「不支持的写法是整条报错还是跳过」——Kazumi 的实际行为是**空/非法选择器整次失败，0 命中/缺字段逐条跳过**（建议 FreeTV 显式规定并写进测试）。
3. **URL 规则**：搜索 URL 必须绝对；`@keyword` 用查询组件编码；选集/剧集 URL 用 RFC 相对解析 + 同站协议跟随 baseURL（`normalizeEpisodeUrl` 的 5 条规则可原样搬为规格与单测）；`usePost` 的「URL 去 query、query 全部转 form body」需照搬才能兼容老规则。
4. **API 子集**：JSONPath 受限子集 + 模板变量（`@keyword/@source/@episodeUrl/@roadIndex/@roadNumber/@episodeIndex/@episodeNumber/@<variables>`）；模板不支持算术与条件，所以 0/1 起始索引都提供；`sourceTemplate` 只替换 `@source`；`chapterMode=api` 时 XPath 字段允许为空。
5. **播放地址的边界**：规则只负责把解析器带到「播放页 URL」；真实媒体地址由 WebView 嗅探（现代 = JS hook `#EXTM3U` + `<video>` 扫描 + 可选原生拦截；legacy = iframe src 的 query 参数中提取 m3u8/mp4）。FreeTV 若不做 WebView 嗅探，需要明确：**哪些 Kazumi 规则在 FreeTV 上根本无法播（所有依赖嗅探的），以及是否引入等价的嗅探/直链接口**——这是规格里最大的架构分叉点。若做等价实现，至少要对齐：现代解析器的 `VideoBridgeDebug(url[,method,body])` 判据（消息含 `http`）、legacy 的 `decodeVideoSource` 正则、`blob:` 跳过、广告域名过滤、非 GET playlist 本地化。
6. **头与反爬**：搜索/选集固定 `referer=baseUrl+'/'` + 随机 UA + 随机 Accept-Language + keep-alive；`plugin.userAgent/referer` 只作用于播放器/下载器；Cookie 仅「验证后内存保存」且只随搜索/API 请求发送、XPath 选集不带；验证 UA 覆盖规则 UA。建议 FreeTV 把「XPath 选集不带 Cookie」列为已知兼容陷阱。
7. **错误模型**：至少区分 5 类：`CaptchaRequired`、`NoResult`、`SearchError(cause)`、`ChapterError(cause)`、以及「部分节点跳过」的诊断列表；取消不包装。UI 上「无结果」与「检索失败」必须分开呈现（Kazumi 的 `PluginSearchStatus` 即此模型）。
8. **广告过滤**：HLS 广告过滤在 Kazumi 是两套实现：播放交给 media-kit/FFmpeg 的 `hls_ad_filter`（外部黑盒），下载用 Dart 的 `M3u8AdFilter`（按 `#EXT-X-DISCONTINUITY` 分组 + 30%/30s/10s 三阈值删组）。freeTV 若要覆盖该字段，下载侧这套启发式可照搬；播放侧需另寻 FFmpeg 对应选项或自行实现同等分组过滤。

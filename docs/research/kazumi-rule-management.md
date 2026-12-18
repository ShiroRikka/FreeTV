# Kazumi 规则管理与 KazumiRules 治理调研（issue #40）

> 只读调研，未修改 FreeTV 仓库、未执行 git 操作、未向 GitHub 发评论。
> 证据来源：`Predidit/Kazumi` 与 `Predidit/KazumiRules` 的 `main` 分支（2026-12-18 通过 `gh api` 拉取；KazumiRules 最新提交为 2026-12-17）。
> 本文对应拟落盘位置 `docs/research/kazumi-rule-management.md`（由主会话统一搬运）。
> 证据标注约定：**【源码确认】**= 直接读到对应代码/文件；**【推测】**= 基于代码或历史的合理推断，未直接写明。
> 文中路径除特别注明外均指仓库相对路径：`Kazumi:...` 指 Predidit/Kazumi；`Rules:...` 指 Predidit/KazumiRules。

---

## 0. 结论速览（TL;DR）

| 问题 | 结论 |
|---|---|
| 默认规则仓库索引 | **硬编码在客户端**：`https://raw.githubusercontent.com/Predidit/KazumiRules/main/index.json`（目录常量 `https://raw.githubusercontent.com/Predidit/KazumiRules/main/` + `index.json`）；规则本体为同目录 `<name>.json`。**【源码确认】** |
| 是否经代理/镜像 | 是。默认镜像为 `gh-proxy`（`https://gh-proxy.org/` + 原始 URL），另有 `ghfast`（`https://ghfast.top/` + 原始 URL）、`gitcode`（`https://raw.gitcode.com/gh_mirrors/ka/KazumiRules/raw/main/` + 相对路径）、`direct`。**镜像只对官方仓库 URL 生效；自定义仓库一律直连**。镜像选择由 `rulesMirror` 设置控制，未设置时继承 `enableGitProxy`（默认 `true`）→ `gh-proxy`。**【源码确认】** |
| 用户能否改地址 | 能。入口：「规则仓库」页右上角链接图标 →「规则仓库地址」对话框；留空=恢复官方默认；需为 http/https 目录或 `index.json` 结尾，拒绝 `github.com` 网页地址、带凭据/查询/片段的 URL。保存到设置键 `ruleRepositoryUrl`。**【源码确认】** |
| 首启/无规则引导 | 首次启动且无规则时进入 4 步 onboarding，最后一步就是规则仓库列表（一键安装）；空规则点「开始使用」会弹二次确认「暂不添加规则？」。**App 不内置任何离线默认规则**。已过 onboarding 后又删空规则时不会强制回到 onboarding，各页显示空态。**【源码确认】** |
| 规则列表展示 | 规则管理页卡片只显示 name、`baseUrl` 的 host、version、「可更新」、「搜索通过」（仅本次启动内存态）；不显示 author / lastUpdate。author / lastUpdate（更新时间）只在「规则仓库」页展示。**【源码确认】** |
| 导入渠道 | 「添加规则」4 项：浏览规则仓库、从剪贴板导入（`kazumi://` base64 规则链接或 JSON）、从文件导入（.json）、新建规则（模板）。没有系统级分享面板；「分享规则」是生成 `kazumi://<base64>` 文本让他人粘贴导入。**【源码确认】** |
| 校验/去重/覆盖 | 导入时校验 name 非空、拒绝 `api > 10`；“同名”按 name 小写比较，输入内后者覆盖前者并计数，落到本地**同名替换**、新名追加。在线更新时额外校验远端 name 与目录名一致、拒绝降级。**【源码确认】** |
| 启用/禁用/排序/删除 | **没有启用/禁用开关**：已安装即生效；靠拖动或菜单上移/下移排序（顺序=播放来源顺序），支持多选批量删除、单条删除。KazumiRules 侧的“下架”是规则文件加 `"deprecated": true`，该规则从 `index.json` 消失。**【源码确认】** |
| 更新检查 | 启动时自动检查（设置 `checkPluginUpdateOnStartup` 默认开）→ toast「检测到 N 条规则可以更新」+ 按钮「全部更新」；规则管理页可「更新全部」/单条「检查更新」；无确认弹窗，全部 toast 反馈。规则仓库目录为**内存缓存 5 分钟**，不落盘。**【源码确认】** |
| 失败/离线降级 | 不自动换镜像、不重试其他镜像；靠错误态里的「重新加载」「切换加速」由用户手动重试。已安装的本地规则始终可用。**【源码确认】** |
| 本地存储 | 规则列表存在文件 `getApplicationSupportDirectory()/plugins/v2/plugins.json`（JSON 数组）；设置项在 Hive box `setting`。与 `index.json` 的关系：`index.json` 只是远端目录/版本比较用，本地只保存规则 JSON 本体与顺序。**【源码确认】** |
| KazumiRules 治理 | 单分支 `main`；根目录 ~91 个规则 json；`update-index.yml` 在每次 push 后跑 `dart script/update_index.dart` 生成 `index.json` 与 README 表格并自动 commit/push；**无 PR 模板、无 CONTRIBUTING、无 JSON Schema、无规则校验 CI**；许可证 MIT。**【源码确认】** |

---

## 1. Kazumi 默认规则仓库地址（必答第 1 条）

### 1.1 硬编码位置与具体 URL【源码确认】

`Kazumi:lib/request/config/api_endpoints.dart:19-28`

```dart
  /// 规则仓库
  static const String pluginShop =
      'https://raw.githubusercontent.com/Predidit/KazumiRules/main/';

  /// 规则仓库镜像
  static const String ghProxyHost = 'gh-proxy.org';
  static const String ghProxyMirror = 'https://$ghProxyHost/';
  static const String ghfastMirror = 'https://ghfast.top/';
  static const String gitcodeMirror =
      'https://raw.gitcode.com/gh_mirrors/ka/KazumiRules/raw/main/';
```

- 同文件 `:8` `static const int apiLevel = 10;`（规则兼容级别，见 §2.4）。
- URL 拼接规则在 `Kazumi:lib/request/config/rules_repository_config.dart:14-22`：`catalogUri(repo)` = 仓库目录 + `index.json`；`ruleUri(repo, name)` = 仓库目录 + `<name>.json`。
- 最终默认请求地址：
  - 目录：`https://raw.githubusercontent.com/Predidit/KazumiRules/main/index.json`
  - 单条规则：`https://raw.githubusercontent.com/Predidit/KazumiRules/main/<规则名>.json`
- 仓库内对 `KazumiRules` 的引用仅出现在 `README.md`（贡献说明链接）与 `api_endpoints.dart`；对 `pluginShop` 的引用集中在 `rules_repository_config.dart`、`rules_repo_client.dart`、`rule_dialogs.dart`（hint 文本）、`test/rules_repository_config_test.dart`。说明没有第二处备用的硬编码仓库。**【源码确认，借助 GitHub code search】**

### 1.2 代理/镜像机制与默认值【源码确认】

- 镜像枚举 `Kazumi:lib/services/network/rules_mirror.dart:4-12`：

```dart
enum RulesMirror implements AccelerationMode { ghProxy, ghfast, gitcode, direct;
  static RulesMirror get current =>
      values.asNameMap()[GStorage.getSetting(SettingsKeys.rulesMirror)] ??
      (GStorage.getSetting(SettingsKeys.enableGitProxy) ? ghProxy : direct);
```

  label/description：`gh-proxy`=“默认镜像”，`ghfast`=“备用镜像”，`GitCode`=“国内镜像”，`直连`=“访问 GitHub”（`:15-28`）。
- 设置默认值 `Kazumi:lib/services/storage/settings_keys.dart:264-294`：
  - `enableGitProxy` 默认 `true`
  - `ruleRepositoryUrl` 默认 `''`（空 = 官方仓库）
  - `rulesMirror` 默认 `''`（空 = 继承 `enableGitProxy`，即默认 `gh-proxy`）
- 请求层 `Kazumi:lib/request/clients/rules_repo_client.dart:13-32`：

```dart
final mirror = url.startsWith(ApiEndpoints.pluginShop)
    ? RulesMirror.current
    : RulesMirror.direct;
...
switch (mirror) {
  RulesMirror.direct => url,
  RulesMirror.ghProxy => ApiEndpoints.ghProxyMirror + url,
  RulesMirror.ghfast => ApiEndpoints.ghfastMirror + url,
  RulesMirror.gitcode => ApiEndpoints.gitcodeMirror + url.substring(ApiEndpoints.pluginShop.length),
}
```

  即默认实际请求为 `https://gh-proxy.org/https://raw.githubusercontent.com/Predidit/KazumiRules/main/index.json`；`ghfast` 为 `https://ghfast.top/https://raw...`；`gitcode` 为 `https://raw.gitcode.com/gh_mirrors/ka/KazumiRules/raw/main/index.json`。**只有以官方 `pluginShop` 开头的 URL 才套镜像；自定义仓库固定直连**（同文件 `:14-16`）。
- `ghProxy` 镜像请求附带 `extra: echExtra`（`rules_repo_client.dart:29`），`rulesRepoDio` 以 ECH 适配器创建（`Kazumi:lib/request/core/dio_factory.dart:27-31,67-89`，`ech_extra` 定义于 `lib/request/core/ech_adapter.dart:10-14`）。`NetworkConfig.fromSettings()` 决定代理/超时（连接与接收超时默认 12s，`lib/request/core/network_config.dart:11-16`），因此系统/应用代理设置对该请求同样生效。
- 切换镜像的入口：
  1. 设置 → 网络设置 → 访问加速 →「规则仓库加速」（`Kazumi:lib/bean/settings/network_mirror_settings.dart:33-40`，`selectAccelerationMode` `:85-122`）
  2. onboarding 的「访问加速」步骤复用同一组件（`Kazumi:lib/pages/onboarding/steps/mirror_settings_step.dart:10-24`）
  3. 规则仓库页加载失败态里的「切换加速」按钮（`Kazumi:lib/pages/plugin_editor/plugin_catalog_view.dart:106-117,256-262`）

### 1.3 用户能否修改默认仓库地址【源码确认】

- 入口：规则管理页「规则仓库」按钮或「添加规则 → 浏览规则仓库」进入 `PluginShopPage`（标题「规则仓库」），右上角链接图标打开 `showRuleRepositoryDialog`（`Kazumi:lib/pages/plugin_editor/plugin_shop_page.dart:16-30`，`lib/pages/plugin_editor/rule_dialogs.dart:274-356`）。
- 对话框文案：`仅添加信任的仓库，第三方规则可以访问任意网站并执行脚本。`；输入框 label「仓库地址」，hint 为 `ApiEndpoints.pluginShop`，helper「填写 index.json 所在目录，留空使用默认仓库」（`rule_dialogs.dart:329-345`）。
- 保存逻辑：`PluginsController.setRuleRepository`（`Kazumi:lib/plugins/plugins_controller.dart:157-169`）→ `RulesRepositoryConfig.normalizeForStorage` 规范化后写入 `ruleRepositoryUrl`；仓库实际变化时清空目录缓存与 single-flight 并 toast「已切换规则仓库」/「已恢复默认规则仓库」（`rule_dialogs.dart:300-319`）。
- URL 校验规则（`Kazumi:lib/request/config/rules_repository_config.dart:24-65`，测试见 `Kazumi:test/rules_repository_config_test.dart`）：
  - 必须 http/https、有 host；不允许 userInfo；不允许 query/fragment；
  - `host == 'github.com'` 直接拒绝：「请使用 raw 文件地址，不要使用 GitHub 仓库网页地址」；
  - 末段为 `index.json`（大小写不敏感）时自动去掉；末段含 `.` 且不以 `/` 结尾则拒绝（「规则仓库地址必须是目录或以 index.json 结尾」）；
  - 规范化结果恰好等于官方 `pluginShop`（或其后接 `index.json`）时存为 `''`，即回到默认仓库（测试 `:63-74`）。
- 自定义仓库页头会显示「自定义仓库（<URL>）」，官方仓库显示「默认仓库（<镜像 label>）」（`plugin_catalog_view.dart:174-180`）。自定义仓库时错误态只提示检查地址与网络，不提供「切换加速」（同文件 `:247-263`）。

### 1.4 首次启动 / 无规则时的引导【源码确认】

- 启动门禁 `Kazumi:lib/pages/init_page.dart:80-85`：

```dart
if (!GStorage.getSetting(SettingsKeys.onboardingCompleted) &&
    pluginsController.pluginList.isEmpty) {
  context.navigate('/onboarding');
  return;
}
```

  `onboardingCompleted` 默认 `false`（`settings_keys.dart:523-527`）。注释说明老安装已有规则时不重新 onboarding。
- onboarding 步骤 `Kazumi:lib/pages/onboarding/onboarding_page.dart:33-51`：`使用约定` →（仅 Android）`更新来源` → `访问加速` → `添加规则`。第一步未点「同意并继续」前不可滑动（`:206-210`）。
- 「添加规则」步骤 = `PluginShopStep`，直接用 `PluginCatalogView.onboarding` 渲染规则仓库列表，标题「添加番剧来源」，副标题「规则决定从哪些站点搜索和播放番剧，添加至少一条即可开始观看。」；头部显示「规则仓库 · 已安装 N」，每项按钮为「安装」/「更新」/「已安装」（`Kazumi:lib/pages/onboarding/steps/plugin_shop_step.dart:6-27`，`plugin_catalog_view.dart:31-42,214-230,343-388`）。
- 收尾 `_finish`（`onboarding_page.dart:119-135`）：若 `pluginList.isEmpty`，弹 `_SkipRulesDialog`「暂不添加规则？」按钮「仍然继续」/「返回添加」，正文「没有规则时无法搜索和播放番剧。之后也可以在规则管理中添加。」（`:228-252`）；确认后写 `onboardingCompleted=true` 并跳默认首页。
- 无离线种子：`PluginsController.init()` 只读 `plugins.json`（或迁移旧版散文件），不注入任何内置规则（`plugins_controller.dart:102-131`）。因此首次启动未安装任何规则，也**不会**自动从默认仓库静默安装规则——只展示列表等待用户点「安装」。**【源码确认】**
- 已过 onboarding 但规则为空（例如全删）：不会再回 onboarding；规则管理页底部空态 `还没有安装规则`（`plugin_view_page.dart:347-351`），Home 搜索无来源。**【源码确认】**

### 1.5 加载失败怎么办（可直接抄的结论）【源码确认】

- **规则仓库页（目录 `index.json` 拉取失败且无缓存列表）**：`GeneralErrorWidget`，标题「无法访问规则仓库」；官方仓库文案「请检查网络连接，或调整加速设置后重试。\n规则仓库加速：<当前镜像 label>」，操作「重新加载」+「切换加速」；自定义仓库文案「请检查自定义仓库地址和网络连接后重试。」，无「切换加速」（`plugin_catalog_view.dart:245-265`）。
- **规则仓库页刷新失败但已有上次列表**：保留列表，头部显示「刷新失败，正在显示上次获取的规则。」（同文件 `:231-234`）。
- **目录结构非法**：根不是 JSON 数组抛 `FormatException('Rule catalog root must be a JSON array')`；逐条容错跳过并打 warn 日志；若非空但全部无效抛 `'Rule catalog contains no valid items'`（`Kazumi:lib/request/apis/plugin_catalog_api.dart:23-44`）。
- **规则管理页（检查更新时目录拉取失败）**：置 `_catalogFailed` 并显示「暂时无法检查更新，已安装的规则仍可使用。」（`plugin_view_page.dart:56-63,335-343`）；页面不阻塞，本地规则照常展示与使用。
- **单条规则下载/更新失败**：toast「导入规则失败」/「更新规则失败」/「保存规则失败」；不修改本地已有规则；批量更新逐条统计失败数并汇总 toast（`plugin_update_actions.dart:19-63`，`plugins_controller.dart:378-494`）。
- **不自动兜底切换**：`RulesRepoClient.getText` 只发一次请求，无多镜像轮询/回退；正确恢复路径是用户手动「重新加载」→ 仍失败则「切换加速」/换镜像或改用直连。**【源码确认，见 `rules_repo_client.dart:13-37` 无循环】**
- **首启离线**：onboarding 规则页同样落到上述错误态，可手动继续；若仍跳过，之后可在规则管理中从剪贴板/文件导入规则（见 §2.3）。**【源码确认】**

---

## 2. 规则管理页与规则编辑页交互

> 命名对照：票面说的 rules-manage / rules-edit 在 Kazumi 中对应 `规则管理`（`PluginViewPage`，路由 `/settings/plugin`）与 `规则编辑器`（`PluginEditorPage`，路由 `/settings/plugin/editor`）；另外还有 `规则仓库`（`PluginShopPage`，`/settings/plugin/shop`）与 `规则测试`（`PluginTestPage`，`/settings/plugin/test`）。路由注册见 `Kazumi:lib/pages/plugin_editor/plugin_module.dart:10-49`；设置入口见 `Kazumi:lib/pages/settings/settings_page.dart:59-64`（「规则管理 / 番剧资源规则」）。README 截图 `static/screenshot/img_5.png`（rules-mange）、`img_6.png`（rules-edit）。

### 2.1 规则管理页（`PluginViewPage`）【源码确认】

- 顶部介绍卡：标题「我的规则」，描述「播放来源按当前列表顺序展示」，按钮「添加规则」「规则仓库」（`plugin_view_page.dart:257-276`）。
- 搜索框：hint「搜索名称或站点」，按 `p.name` 或 `p.baseUrl` 匹配（`:236-244,278-290`）。
- 筛选/操作行：FilterChip「全部 N」/「可更新 M」；「更新全部」按钮；多选态下「全选当前列表 / 取消全选」（`:292-333`）。
- 顶部 AppBar：多选切换（批量选择/退出多选）；多选态标题「已选择 N 条」，右上角删除所选（`:198-221`）。
- 列表项（`RuleCard`，`:369-435`）：
  - title = `plugin.name`
  - subtitle = `Uri.tryParse(plugin.baseUrl)?.host ?? plugin.baseUrl`（站点 host）
  - tags：`plugin.version`；满足可更新时「可更新」；`validityTracker.isSearchValid(name)` 时「搜索通过」（仅本次启动内存在过成功搜索，`lib/services/plugin/plugin_validity_tracker.dart:1-16`）
  - trailing：多选态为 Checkbox；更新中为 loading；否则「⋯」菜单 + 可排序时拖动手柄
  - **不显示** author、lastUpdate；本地 `Plugin` 模型也不含这两个字段（见 §4）
- 交互：
  - 单击卡片 → 规则编辑器（传入当前 plugin）；长按 → 进入多选并选中该项（`:381-392`）
  - 菜单 `_menu`（`:444-484`）：编辑规则、测试规则、检查更新、分享规则、上移、下移、删除规则（destructive）。首项禁用上移、末项禁用下移
  - 删除：`confirmRuleDeletion` 二次确认，标题「删除这条规则？」/「删除 N 条规则？」，正文列前 5 个名字，按钮「保留」/「删除」；成功后 toast「已删除 N 条规则」，失败 toast「删除规则失败，请重试」（`:141-159`，`rule_dialogs.dart:85-109`）
  - 排序：`ReorderableListView.builder`，`buildDefaultDragHandles:false`，仅在有拖动柄时（`query.isEmpty && !_updatesOnly && !_selecting`）可拖；`onReorderItem` → `controller.onReorder` → 失败 toast「保存规则顺序失败」（`:245-253,161-167`）。菜单上移/下移走同一 `_reorder`
  - 排序持久化失败回滚：`onReorder` 先乐观移动，写盘失败且未被更新 revision 覆盖时恢复原列表（`plugins_controller.dart:233-256`）
  - 无「启用/禁用」开关：grep 规则管理/编辑/仓库三页无启用/禁用/开关类控件（仅有编辑器里的行为开关）；已安装即全部生效，顺序即播放来源展示顺序。**【源码确认】**
- 空态：`GeneralEmptyState('还没有安装规则')`；筛选/搜索无结果时「没有符合条件的规则」/「没有可更新的规则」+「显示全部规则」（`:347-367`）。

### 2.2 规则仓库页（`PluginShopPage` + `PluginCatalogView`）【源码确认】

- 头部介绍卡：「发现更多来源」；描述为 `自定义仓库（<URL>）` 或 `默认仓库（<镜像 label>）`（`plugin_catalog_view.dart:174-180`）。
- 搜索框：hint「搜索规则或作者」，按 `item.name` / `item.author` 小写匹配（`:131-137,182-194`）。
- 筛选：FilterChip「全部 N」「已安装 M」「可更新 K」（`:196-211`）。
- 排序：KazumiMenuButton，切换「最近更新」（按 `lastUpdate` 降序）/「名称排序」（`:144-168,221-224`）。
- 刷新按钮：`RefreshIconButton`，显式刷新绕过 5 分钟缓存（`:225-229,74-104`）。
- 卡片（`:298-331`）：title=name；subtitle=`作者 · <author>`（author 为空则无）；tags=version + 「含验证支持」（`antiCrawlerEnabled`）；caption=「更新于 yyyy-MM-dd」（`lastUpdate` 为毫秒时间戳，`>0` 才显示）；按钮：未安装「安装」、已安装「已安装」（灰态）、可更新「更新」、进行中「安装中/更新中」。
- 安装/更新动作：`_install` → `updatePluginWithFeedback(controller, item.name, installing: status == install)` → `tryUpdatePluginByName`（`:119-129`，`plugin_update_actions.dart:19-40`）。
- 状态判定：`pluginStatus` 同名规则比较版本（远端更新为 `update`，否则 `installed`），否则 `install`（`plugins_controller.dart:325-338`）；版本比较 `needUpdate` 按 `.` 分段转 int 比较，解析失败则回退为字符串不等（`:317-323`，`lib/utils/version.dart:3-19`）。

### 2.3 添加/导入渠道【源码确认】

`规则管理 → 添加规则` 弹 `showRuleAddDialog`（`Kazumi:lib/pages/plugin_editor/rule_dialogs.dart:14-83`），4 个选项：

| 选项 | 文案 | 行为（`plugin_view_page.dart:77-130`） |
|---|---|---|
| 浏览规则仓库 | 发现并安装社区规则 | `pushNamed('/settings/plugin/shop')` |
| 从剪贴板导入 | 粘贴规则链接或 JSON | 读取剪贴板文本作为初值打开 `showRuleImportDialog` |
| 从文件导入 | 读取本地 JSON 规则文件 | `FilePicker` 仅 `json`、`withData:true`，utf8 解码后 `PluginImportParser.parse` |
| 新建规则 | 从模板开始编写 | `pushNamed('/settings/plugin/editor', arguments: Plugin.fromTemplate())` |

- 导入对话框（`rule_dialogs.dart:167-272`）：
  - 说明文案：「支持多条 kazumi:// 链接、单条 JSON 或 JSON 数组。同名规则会被替换。」
  - 按钮「导入规则」；成功 toast「已导入 N 条规则，跳过重复 D 条，失败 F 条」；保存失败提示「保存失败，内容已保留，请重试。」
  - 无导入前预览/逐条确认；解析与写入一步完成。
- 分享规则（`rule_dialogs.dart:111-165`）：生成 `kazumi://` + base64(规则 JSON)（`lib/utils/encoding.dart:24-27`），弹窗可选中复制、按钮「复制链接」toast「规则链接已复制」。**不是系统分享面板**；对方需在「添加规则 → 从剪贴板导入」粘贴。
- 系统深链接：`KazumiDeepLink.parse` 只识别 `kazumi://bangumi/<id>` 与 `kazumi://search?query=`；`kazumi://` 规则链接不经 OS 深链处理（`lib/services/deep_links/kazumi_deep_link.dart:4-21`）。即规则链接只是文本导入格式。**【源码确认】**
- 文件导入不校验来源/签名，仅结构解析与字段校验（见下）。

### 2.4 校验、去重与覆盖【源码确认】

- 导入解析 `Kazumi:lib/services/plugin/plugin_import_parser.dart`：
  - `parse`（`:28-90`）：先尝试整段 `json.decode`：数组逐条 `_parseEntry`，对象当单条（`:49-56`）；否则用 `findKazumiRuleLinkSegments` 抽取所有 `kazumi:`/`kazumi://` 段逐段 base64 解码（`:57-73`，解码 `:107-143`，宽松支持 URL-safe/无 padding/折行/前后夹带文字）。
  - `_parseEntry`（`:145-175`）：条目须为 Map 或 `kazumi://` 字符串或（字符串化链接）；`Plugin.fromJson` 容错解析（缺省值见 `plugins.dart:80-119`）；**校验 name 去空白后非空**；**`plugin.requiresNewerClient`（`int.parse(api) > ApiEndpoints.apiLevel`，即 >10）则拒绝**「规则需要更高版本客户端」；失败文案「第 N 条：<error>」。
  - 输入内去重（`:75-83`）：`pluginNameKey(name) = name.toLowerCase()`（`plugins.dart:17`），**后者覆盖前者**并累加 `duplicateCount`。
  - 空输入返回失败「导入内容为空」；既非 JSON 也无 `kazumi://` 报「未找到有效的 JSON 或 kazumi:// 规则链接」。
- 写入本地 `updatePlugins`（`plugins_controller.dart:222-231` → `_replacePlugin` `:171-183`）：按小写 name 匹配，**同名替换**、不存在则 append；整批一次写盘，失败回滚内存列表（`:197-213`）。即导入=合并覆盖，不做“仅新增”保护。
- 在线目录解析 `PluginCatalogApi.parsePluginList`（`plugin_catalog_api.dart:23-55`）：根须为数组；每项 `PluginHTTPItem.fromJson` 要求 `name`/`version`/`useNativePlayer`/`author` 非空类型可赋值（`lastUpdate` 缺省 0，`antiCrawlerEnabled` 兼容读 `antiCrawlerConfig.enabled`，`modules/plugin/plugin_http_module.dart:18-30`）；坏项跳过计数。
- 在线单条下载校验 `_preparePluginUpdate`（`plugins_controller.dart:378-435`）：
  1. 下载失败 → `failed`
  2. 远端 `name` 必须与目录名小写相等，否则拒绝（`FormatException('Downloaded rule name ... does not match ...')`）→ `failed`，随后把 `remotePlugin.name` 规范为目录名拼写（`:395-407`）
  3. `requiresNewerClient` → `requiresNewerClient`（toast「规则需要更高版本客户端」，`plugin_update_actions.dart:34`）
  4. 本地已有同规则且远端不比本地新 → `notNewer`（toast「远程规则版本不高于本地，已跳过更新」）——**不降级**，防止镜像滞后（`:430-433`）
- 编辑器保存校验（`plugin_editor_page.dart:963-1097`）：仅对 API 模式字段做必填/结构校验（请求地址非空、JSON 头/查询/体解析、`ApiRuleStrategy.validateSearchConfig/validateChapterConfig`）；XPath 模式不做非空拦截。保存前不会检查 name 重复（直接 `updatePlugin` 同名替换）。

### 2.5 规则编辑器（`PluginEditorPage`）【源码确认】

- 标题「规则编辑器」；头部 `RulePageIntro`，新规则显示「编写新规则」，摘要为 `host · 搜索 XPath/API · 选集 XPath/API`（`rule_management_widgets.dart:11-21`，`plugin_editor_page.dart:447-456`）。
- 四个分段 tab：基本 / 搜索 / 选集 / 高级（`:472-481`）。
  - 基本：规则名称、规则版本、基础地址（URL）
  - 搜索/选集：各自「规则类型」XPath|API 分段切换 + 对应字段（XPath：方法 GET/POST、搜索地址、结果列表、名称、链接；选集：线路列表、剧集列表；API：方法、请求地址、请求头 JSON、查询 JSON、请求体类型 无/JSON/表单、请求体 JSON、JSONPath 字段……）
  - 高级：简易解析（`useLegacyParser`）、广告过滤（`adBlocker`）、UA、Referer；XPath 模式下还有「反反爬虫」（验证类型 图片/自动点击/自定义脚本、验证页检测 XPath/文本/正则、验证码图/输入框/按钮/脚本）
- 底部 `测试规则`（跳 `PluginTestPage`，传入当前编辑结果）与 `保存`（`updatePlugin` 后 pop）；保存出错顶部 errorContainer 展示并滚回顶部（`:406-428,490-527,1130-1138`）。
- 不会暴露/编辑的字段：`author`、`lastUpdate`、`deprecated`（本地模型无这些字段）；`type`、`muliSources`、`useWebview`、`useNativePlayer` 见不得编辑但会原样保留（`:220-225,972-1012`）。使用 API 模式保存时 `api` 自动写成当前 `ApiEndpoints.apiLevel`（`:976-978`）。
- 规则测试页 `PluginTestPage`：输入关键词执行搜索、展示解析结果/诊断信息/选集线路，支持取消（`plugin_test_page.dart:22-90`）。**只读/调试用，不影响已安装列表**（测试页不写盘，代码未见 `updatePlugin` 调用）。**【源码确认，依据文件内未引用 controller】**

---

## 3. 规则更新：检查、提示与降级

### 3.1 检查时机【源码确认】

| 时机 | 触发 | 缓存/条件 |
|---|---|---|
| App 启动 | `InitPage._pluginInit` → `pluginsController.init()` 后异步 `_pluginUpdate`（`init_page.dart:275-311`）→ `checkPluginUpdatesOnStartup(enabled: checkPluginUpdateOnStartup)`（`plugins_controller.dart:309-315`） | 设置 `checkPluginUpdateOnStartup` 默认 `true`；开关位于 设置 → 更新设置 →「启动时检查更新 / 规则更新」（`pages/settings/update_settings.dart:36-47`）。关闭时直接返回 0 |
| 进入规则管理页 | `initState` → `ensurePluginCatalog()`（`plugin_view_page.dart:44-63`） | 目录若 5 分钟内刷新过则复用内存结果（`_pluginCatalogMaxAge = Duration(minutes: 5)`，`plugins_controller.dart:88,146-150,300-307`） |
| 进入规则仓库页 | `initState` → `ensurePluginCatalog()`；点刷新 → `refreshPluginCatalog()`（`plugin_catalog_view.dart:58-104`） | 显式刷新绕过 5 分钟窗口 |
| 手动单条 | 规则管理菜单「检查更新」→ `_updateOne`（`plugin_view_page.dart:169-189`） | 先 `ensurePluginCatalog`，状态 `updatable` 才下载；`notInCatalog` toast「规则仓库中没有当前规则」；否则 toast「规则已是最新」；异常 toast「检查规则更新失败」 |
| 手动全部 | 规则管理「更新全部」/ 启动 toast 的「全部更新」→ `updateAllPluginsWithFeedback(ensureCatalog: true/false)`（`plugin_update_actions.dart:4-17`） | 启动 toast 走 `ensureCatalog:false` 复用刚拉到的目录 |

### 3.2 提示与确认【源码确认】

- 启动检查发现可更新：`KazumiDialog.showToast('检测到 N 条规则可以更新', showActionButton: true, actionLabel: '全部更新', duration: 5s)`（`init_page.dart:299-310`）。
- 单条/批量均**无确认对话框**：直接 toast「更新中」→ 完成后 toast 结果。批量结果文案：无候选「没有可更新的规则」；全成功「更新成功 N 条」；混合「更新完成：成功 a 条，不兼容 b 条，已跳过 c 条，失败 d 条」（`plugin_update_actions.dart:42-63`）。
- `检查更新` 菜单项在 `_updating` 时禁用；`更新全部` 在更新中或有单条更新中时禁用（`plugin_view_page.dart:307-315,464`）。
- 批量并发上限 4（`_maxConcurrentRuleDownloads = 4`，`plugins_controller.dart:89,496-518`）；结果按名称顺序聚合，写盘一次；失败不影响其他条目的成功写入（仅成功项写入）。
- 目录刷新后按 `pluginNameKey` 建索引 `_pluginCatalogByName`；`pluginUpdateStatus` 返回 `unknown`（目录没刷新过）/ `notInCatalog` / `updatable` / `latest`（`plugins_controller.dart:340-351`）。

### 3.3 失败与离线降级【源码确认】

- 启动检查失败：`_pluginInit`/`_pluginUpdate` 捕获异常静默返回，不打扰用户（`init_page.dart:288-298`）。
- 规则管理目录失败：`_catalogFailed=true` 显示「暂时无法检查更新，已安装的规则仍可使用。」（`plugin_view_page.dart:335-343`）；`更新全部` 后若目录不可用也会把 `_catalogFailed` 置回失败态（`:72`）。
- 规则仓库错误态与「切换加速」见 §1.5。
- 单条更新结果枚举 `PluginUpdateResult { updated, requiresNewerClient, failed, notNewer }`（`plugins_controller.dart:24`）；持久化失败被 `_mutateAndPersist` 回滚并 toast「保存规则失败」。
- 目录缓存不持久化：重启后首次进入/启动检查必重新请求；离线时只能看到本地已安装规则（没有“上次目录”磁盘缓存）。`pluginHTTPList`、`_pluginCatalogRefreshedAt` 均为内存字段（`:82-83,94-95`）。

---

## 4. 本地存储与 `index.json` 的关系

### 4.1 存储位置与格式【源码确认】

- 规则列表：`Kazumi:lib/plugins/plugins_controller.dart:99-131`
  - 目录：`${getApplicationSupportDirectory().path}/plugins/v2/`（注释：v2 目录与旧版区分）
  - 文件：`plugins.json`，内容为 `Plugin.toJson()` 的 JSON 数组（`:133-134,258-271`）
  - 写入：`_mutateAndPersist` 经 `AsyncSerialQueue` 串行化，写盘失败回滚内存并上报（`:185-213`）；排序写入单独带乐观回滚（`:233-256`）
  - 迁移：`plugins/v2/plugins.json` 不存在时，把旧版 `plugins/*.json`（1.5.1 之前每条规则一个文件）逐个读入后删除并写 `plugins.json`（`:115-131`）
- `Plugin` 持久化字段（`plugins.dart:150-182`）：`api, type, name, version, muliSources, useWebview, useNativePlayer, usePost, useLegacyParser, adBlocker, userAgent, baseURL, searchURL, searchList, searchName, searchResult, chapterRoads, chapterResult, referer, searchMode, chapterMode, searchApiConfig（仅 api 模式或 URL 非空时写出）, chapterApiConfig（同前）, antiCrawlerConfig`。
  - **没有** `author`、`lastUpdate`、`deprecated`。
- 设置项：Hive box `setting`（`Kazumi:lib/services/storage/storage.dart:154-162`，`_setting = await _openBoxSafe<dynamic>('setting')`），键：
  - `ruleRepositoryUrl`（默认 `''`）`settings_keys.dart:269-273`
  - `rulesMirror`（默认 `''`）`:290-294`
  - `enableGitProxy`（默认 `true`）`:264-268`
  - `checkPluginUpdateOnStartup`（默认 `true`）`:66-70
  - `onboardingCompleted`（默认 `false`）`:523-527
  - 规则本体与设置分离：前者是明文 JSON 文件，后者在 Hive。

### 4.2 本地规则 vs `index.json` 字段对应【源码确认】

`Rules:index.json` 每条：`name, version, useNativePlayer, antiCrawlerEnabled, author, lastUpdate`（示例见 §5.3）
客户端 `PluginHTTPItem`（`modules/plugin/plugin_http_module.dart:1-32`）读取同名字段，`antiCrawlerEnabled` 兼容 `antiCrawlerConfig.enabled`，`lastUpdate` 缺省 0。

| 字段 | 在 index.json | 在规则 `<name>.json` | 客户端用途 |
|---|---|---|---|
| name | ✅（生成自规则文件） | ✅ | 目录展示、安装/更新匹配（小写）、下载 URL |
| version | ✅ | ✅ | 安装态/可更新比较（点分 int 比较，失败回退不等） |
| useNativePlayer | ✅（必填 bool，生成脚本校验） | ✅ | 目录解析要求存在；主要业务字段 |
| antiCrawlerEnabled | ✅（含验证支持标签） | 源自 `antiCrawlerConfig.enabled` | 规则仓库卡片标签「含验证支持」 |
| author | ✅（缺省 `''`） | 可选（无则 `''`） | 规则仓库卡片副标题「作者 · X」与搜索；不入本地 `Plugin` |
| lastUpdate | ✅（git 最后提交时间戳 ms） | ❌（不手写） | 规则仓库「更新于 yyyy-MM-dd」与排序；不入本地 `Plugin` |
| api | ❌ | ✅ | 兼容性（> `apiLevel` 拒绝导入/更新） |
| deprecated | ❌（deprecated 文件不进 index） | ✅ 仅下架规则有 | **客户端不读取**；仅影响 index 是否收录 |

- `index.json` 是“可用规则目录 + 版本清单”；规则正文仍需按 `<name>.json` 单独下载（`PluginCatalogApi.getPlugin`，`plugin_catalog_api.dart:57-65`）。本地 `pluginList` 是用户已安装的规则副本，独立于 `index.json`；目录里没有的已安装规则依然保留且可用，只是更新状态为 `notInCatalog`。**【源码确认】**
- 目录加载写入内存 `pluginHTTPList`；切换仓库时清空（`setRuleRepository`，`plugins_controller.dart:157-169`）。

---

## 5. KazumiRules 仓库治理

### 5.1 目录结构【源码确认】

`main` 分支（另有 `revert-61-script` 分支，与治理无关）根目录：

- 规则文件：91 个 `<规则名>.json`（总数 92 个 json 减去 `index.json`；`gh api .../git/trees/main?recursive=1` 统计）
- `index.json`（目录，由脚本生成）
- `README.md`（上半人工、下半由脚本生成表格）
- `LICENSE`（MIT，`Copyright (c) 2024 Predidit`）
- `.github/workflows/update-index.yml`（唯一 workflow）
- `script/update_index.dart`、`script/check_deprecated_rules.dart`
- **不存在**：`.github/PULL_REQUEST_TEMPLATE.md`、`CONTRIBUTING.md`、JSON Schema、校验类 workflow、ISSUE 模板、CODEOWNERS（tree 列表未出现）。

### 5.2 index.json / README 生成方式【源码确认】

`.github/workflows/update-index.yml`：

- 触发：`on: push`（所有分支任意 push）+ `workflow_dispatch`
- 环境：`TZ: Asia/Shanghai`
- 步骤：`actions/checkout@v4`（`fetch-depth: 0`，为取 git 历史时间戳）→ `dart-lang/setup-dart@v1` → 配置 `github-actions[bot]` 身份 → `dart script/update_index.dart` → `git push`

`script/update_index.dart` 逻辑：

1. 扫描根目录 `*.json`，排除 `index.json`（`:18-23`）
2. `json['deprecated'] == true` 直接跳过（`:39-42`）→ 被下架的规则不出现在 index/README
3. 必填校验并跳过：`name` 非空、`version` 非空、`useNativePlayer` 存在且为 bool（`:44-68`）；JSON 解析失败也跳过并打警告
4. `lastUpdate` = `git log -1 --format=%at <file>` × 1000（毫秒）；取不到用当前时间（`:70-88`）
5. `antiCrawlerEnabled` = `antiCrawlerConfig.enabled == true`（`:90-93`）
6. 条目字段固定 6 个：`name, version, useNativePlayer, antiCrawlerEnabled, author(json['author'] ?? ''), lastUpdate`（`:95-103`）
7. 按 `name` 小写排序（`:120-122`），2 空格缩进写入 `index.json` 并补尾换行（`:124-126`）
8. `updateReadmeTable`（`:167-217`）：定位 `## Available Rules`，重写其下表格 `| Name | Version | Last Update |`（日期 `yyyy-MM-dd`，本地时区由 workflow 的 `TZ=Asia/Shanghai` 决定）；找下一个 `#` 标题作为结束
9. 若 `index.json`/`README.md` 有变化：`git add` + `git commit -m 'chore: update index.json and README.md'`（`:135-149`），随后 workflow 执行 `git push` 推回 main

`script/check_deprecated_rules.dart`：读取 `index.json` 的 name 集合，按文件名（去 `.json`）判断：不在 index 且无 `deprecated` 字段 → 在文件头插入 `"deprecated": true` 并提交 `chore: update deprecated status for rules`；在 index 且带 `deprecated` → 移除标记（`:17-24,49-99`）。**该脚本未被任何 workflow 调用**（唯一 workflow 只跑 `update_index.dart`；GitHub code search `check_deprecated_rules` 在仓库内 0 命中），应为维护者本地/手动执行。**【源码确认】**

### 5.3 index.json 现状与约定【源码确认】

- 生成于 2026-12-17T14:01:22Z 的 bot 提交 `d269f353`（紧接贡献者 PR `add blbl (#245)` 合并，`1ef4a864`）。
- 当前收录 14 条（按 name 不区分大小写排序）：7sefun、AGE、blbl、cyfz、dalvdm、DM84、Fantuan、giriGiriLove、LMM、mgnacg、moonci、mutefun、xzh、zakoway；其余约 77 个规则文件未入 index（带 `deprecated: true` 或缺字段被跳过）。
- 条目示例（`index.json:1-9`）：

```json
{
  "name": "7sefun",
  "version": "1.3",
  "useNativePlayer": true,
  "antiCrawlerEnabled": false,
  "author": "",
  "lastUpdate": 1786362131000
}
```

- `author`：当前 14 条全部为 `""`；Kazumi README「贡献」写「您可以自由选择是否在规则中留下您的ID」；`update_index.dart:101` 缺省 `''`、客户端 `PluginHTTPItem` 要求该键存在但允许空串且 UI 空串不显示（`plugin_catalog_view.dart:308-309`）。规则文件内写 `author` 即被带入 index（脚本 `json['author']`）。**【源码确认】**
- `version`：自由字符串（如 `1.3`、`1.6`）；客户端按 `.` 分段整数比较，非数字会抛异常并退化为字符串不等（`plugins.dart:186`、`plugins_controller.dart:317-323`、`utils/version.dart:3-19`）。规则开发文档建议提交仓库时从 `1.0` 起、规则变化即递增（kazumi.app 文档）。
- `lastUpdate`：不手写，git 最后修改时间自动生成。
- `deprecated`：规则文件顶层可选 bool，仅用于下架；客户端不读该字段。

### 5.4 README 内容与 API Level 表【源码确认】

`Rules:README.md`：

- 标题/简介；`## Contributing Guidelines 贡献指南` 三条（仅提交/更新 `*.json` 规则文件；不要手动修改 `index.json` 与 `README.md`；PR 合并后自动更新）
- API Level 与 Kazumi 版本表：Level 1（≥1.0.0，无额外能力）、2（≥1.3.0 POST）、3（≥1.3.6 Referer + Legacy Parser）、4（≥1.6.8 同 3 标注）、5（≥1.9.3 + HLS 广告过滤）；功能说明各一段（POST 示例 mandao.json、Legacy Parser 示例 xfdm.json）
- `## Available Rules`：自动生成表格（当前 14 行）
- 与客户端现状的差异：客户端 `ApiEndpoints.apiLevel = 10`（`api_endpoints.dart:8`），README 表只列到 Level 5；规则文件里也有 `"api": "7"`/`"8"`（如 LMM.json `"api":"7"`、huazidm.json `"api":"8"`）。**【源码确认差异；推测为 README 表格未随客户端更新】**

### 5.5 贡献与审核约定【源码确认 + 历史观察】

- 仓库内唯一的书面贡献约定就是 README 的 3 条 + 开发者文档站（见 5.6）：
  - 只 PR 规则文件，不动 `index.json`/`README.md`
  - 由 `update-index.yml` 自动生成并提交
- 无 PR 模板、无 CONTRIBUTING 文件、无标签/里程碑规则、无自动 schema 校验（以上为“未找到”，不是“一定没有”）。
- 可观察的历史实践（`repos/Predidit/KazumiRules/commits`、`/pulls`）：
  - 外部贡献者规则 PR：`add blbl (#245)`、`Update DM84.json to version 1.5 (#243)`、`add zakoway (#242)`、`feat: add cycani rule (#241)`、`fix(dm84): ... (#237)` 等，合并后紧跟一条 bot 提交 `chore: update index.json and README.md`；PR 标题风格不统一（中英混用、带不带 `feat/fix` 都有）。
  - 维护者（Predidit）直接向 main 提交规则变更，出现 `add <name>` / `update <name>` / `enable <name>` / `disable <name>` 等消息，例如 `enable Fantuan`（9c4ad072）、`disable huazi`（8f36c5e3）、`disable bnl.json`（ed4a4a35）、`disable xfdmnext`（a8a7f67d）。
  - **“下架/启用”的机制**（看提交 diff 确认）：
    - `disable huazi` → 在 `huazidm.json` 第 1 个字段加 `"deprecated": true`（+1 -0），下一次 bot 提交后该规则从 index/README 消失
    - `enable Fantuan` → 移除 `"deprecated": true`，同时把规则从 `2.0` 改到 `3.0`（+32 -18，`baseURL`/`searchURL` 等同步更新），bot 提交后重新进入 index
  - 即：**启用/下架由维护者在规则文件中加/去 `deprecated: true` 完成**，index/README 一律由 bot 生成。当前也没有独立 workflow 运行 `check_deprecated_rules.dart` 来强同步。
  - 合并前的审核：仓库无自动化检查，PR 通过后直接进入 main（推测由维护者人工审阅规则是否可用；`update-index.yml` 不校验规则运行效果，只做字段存在性校验）。**【推测部分已标注】**
- 过时信息提醒：KazumiRules issue #10（2024-07）里 Predidit 曾回答“index.json 里增加你要添加的规则的对应信息”，与现行 README「请勿手动修改 index.json 和 README.md」冲突，旧指引已过时。

### 5.6 规则开发/贡献文档位置【源码确认 + 网页读取】

- `Kazumi:README.md:103-105`：「欢迎向我们的 [规则仓库](https://github.com/Predidit/KazumiRules) 提交您的自定义规则。您可以自由选择是否在规则中留下您的ID。详细的规则编写教程可以参考 [规则开发文档](https://kazumi.app/docs/rules/develop-rules)」。
- 文档站（2026-12-18 读取）：
  - `https://kazumi.app/docs/rules/develop-rules`「XPath 规则开发」：以 dm539.com 为例逐字段讲解 Name、Version（提交仓库建议从 `1.0` 起并递增）、BaseURL、SearchURL（`@keyword`）、SearchList/SearchName/SearchResult、ChapterRoads/ChapterResult；提到入口 `我的 → 规则管理 → 添加规则 → 新建规则`；末尾「高级选项」（简易解析、广告过滤、User-Agent、Referer、反反爬虫）与「POST 搜索」（示例 mengdao.tv）、「网站阻止打开开发者工具」；下一步链接「XPath 规则示例」（`develop-rules-example`）。
  - 文档站未在本次读取中出现“如何提交 KazumiRules PR”的专门页面（README 的 3 条为仓库内唯一书面说明）；`static/doc/CONTRIBUTING.md` 是 Kazumi 客户端开发贡献指引（Conventional Commits、PR 大小、AI 披露、KiloCode Bot 自动审查），不涉及规则仓库。**【“未找到专门提交页”为有限检索结论】**

### 5.7 Schema 校验与许可证【源码确认】

- Schema：无 JSON Schema 文件、无 CI 校验 workflow。最接近的“校验”：
  - `update_index.dart` 的存在性校验（name/version/useNativePlayer bool）；不合格只跳过不报错
  - 客户端 `Plugin.fromJson` 非常宽松（`api` 缺省 `'1'`、`type` 缺省 `'anime'`、字符串字段缺省 `''`；`plugins.dart:80-119`；`requiresNewerClient` 对 `int.parse(api)` 会抛错）；目录条目解析要求 `name/version/useNativePlayer/author` 可赋值，否则跳过（`plugin_http_module.dart:18-31`、`plugin_catalog_api.dart:46-55`）
  - 客户端测试覆盖：`Kazumi:test/plugin_import_parser_test.dart`、`test/rules_repository_config_test.dart`、`test/plugin_api_config_test.dart` 等（Kazumi 侧单测，不作用于 KazumiRules PR）
- 许可证：
  - KazumiRules 仓库：MIT（`Rules:LICENSE` 头：`MIT License / Copyright (c) 2024 Predidit`；GitHub API 亦报 `spdx_id: MIT`）；规则文件内无逐文件许可证头，按仓库 LICENSE 整体授权
  - Kazumi 客户端：GPL-3.0（`Kazumi:LICENSE`，`README.md:168-172` 免责声明）
  - 两者许可证不同（规则文件以 MIT 托管，客户端 GPL-3.0）；【推测】这是有意让规则可被其他项目复用，但仓库未写明理由

---

## 6. 给两张决策票的可引用要点

### 6.1「定稿规则导入与管理交互规格」可对照的事实

1. 默认仓库是官方 raw 目录（`raw.githubusercontent.com/Predidit/KazumiRules/main/`），默认经 `gh-proxy` 镜像；自定义仓库直连且不支持镜像；空白输入等价官方。加载失败不自动换镜像，错误态给出「重新加载」/（官方时）「切换加速」。
2. 首启无规则走 onboarding 的「添加规则」步骤（同规则仓库列表）；跳过需二次确认；没有内置种子规则，也不自动静默安装。
3. 规则管理页 = 本地已安装列表：name + host + version（+ 可更新 / 搜索通过）；无 author/无更新时间/无启用开关；排序=播放来源顺序；删除需确认；支持多选批量删除；目录更新检查结果放在顶部状态条而不是弹窗。
4. 导入 4 渠道（仓库 / 剪贴板 / 文件 / 新建）；剪贴板/文件统一走“JSON 对象、JSON 数组、多条 `kazumi://` base64 链接”解析；同名（小写）覆盖；单批失败计数 toast；不预览。
5. 在线更新规则：仅在远端版本更高时覆盖；同名不匹配/客户端过低/非更新版本分别有明确结果文案；不降级；批量并发 4、结果汇总 toast。
6. 规则仓库页：搜索（名称/作者）、筛选（全部/已安装/可更新）、排序（更新时间/名称）、显式刷新、卡片展示作者与更新时间（本地管理页不展示）。
7. 规则链接分享 = `kazumi://<base64(规则 JSON)>` 文本，不是系统分享面板，也不是 OS 深链；`kazumi://` OS 深链仅用于 bangumi/search。

### 6.2「定稿 TakanashiRules 仓库结构与治理规格」可对照的事实

1. 目录扁平：根目录 `<name>.json` 规则文件 + `index.json` + `README.md` + `LICENSE` + 生成脚本 + 1 个 workflow；规则名与文件名同名（index 用规则内 `name`，且 `check_deprecated_rules.dart` 以文件名判断活跃）。
2. index 条目 6 字段：`name, version, useNativePlayer, antiCrawlerEnabled, author, lastUpdate`；`lastUpdate` 由 git 提交时间生成；`author` 可选缺省 `''`；`deprecated: true` 为下架标记且不写入 index；生成脚本对缺 name/version/useNativePlayer 的文件静默跳过。
3. 生成链路：push 后单 workflow 跑 Dart 脚本，写 index.json + 重写 README 表格，bot 自动 commit（`chore: update index.json and README.md`）并 push；贡献者被要求不手改这两个文件。
4. 治理缺口（可作为 TakanashiRules 改进项）：无 PR 模板/贡献文档（仅 README 3 条）、无 JSON Schema、无 PR 校验 CI（字段校验只发生在合并后的 index 生成阶段，且不阻断）、`check_deprecated_rules.dart` 未接入 workflow、无 `deprecated` 的客户端提示（客户端只是当作不在目录）。
5. 许可证采用 MIT（与客户端 GPL-3.0 分离）；规则文件本身不带许可证；README 的 API Level 表落后于客户端 `apiLevel=10`（客户端以 `api > 10` 判定“需要更高版本客户端”）。

---

## 7. 未找到 / 未验证事项

1. **未找到**除 `ApiEndpoints.pluginShop` 之外的第二处默认规则仓库 URL，也未找到随包内置的离线规则/规则目录（`assets/` 下无规则 json，`PluginsController.init` 不注入）。
2. **未找到** Kazumi 在首启时自动从规则仓库拉取并静默安装规则的逻辑（onboarding 仅展示列表等用户点安装）。
3. **未找到** KazumiRules 的书面审核约定、PR 模板、CONTRIBUTING、schema、规则有效性 CI；结论基于仓库 tree、唯一 workflow 与历史 commit/PR 列表。
4. **未找到** `check_deprecated_rules.dart` 的自动触发入口（无 workflow、仓库内无引用）。
5. 仅通过源码与文档做静态分析，**未运行 Kazumi App**；所有 UI 交互描述均来自 Dart 源码（组件文案、状态流转），未截图验证实际渲染效果。
6. 未逐个统计 91 个规则文件中带 `deprecated: true` 的准确数量（通过 index 收录 14 条与 `update_index.dart` 跳过逻辑推断其余为下架或缺字段）。

# jin18 源清单与 LunaTV-config 来源合规核查（issue #56）

> 只读调研记录。采集时间：**2026-12-18T16:35Z（北京时间 2026-12-19 00:35）**。
> 证据基线：`hafrey1/LunaTV-config` 主分支 HEAD `8993e6640eb7a79982d042fbb33fb2c976e963d5`（2026-12-17T17:09:23Z），`jin18.json` blob `5ab52b9042f0ee797d41814ff44368afbbe77dd3`（4643 字节）；`mtvpls/MoonTVPlus` 主分支 HEAD `a9f0879791e895b24bf1f8baca0b8ae1cca4fac9`（2026-12-02T12:21:54Z）。
> 本文所有许可/版权表述是工程侧通行理解，**不是法律意见**。

---

## 0. 结论先行

1. **`jin18.json` 实测 28 条源，与票面一致**（`cache_time: 7200`，顶层仅有 `cache_time` 与 `api_site` 两个键）。但仓库 README 的「配置源对比」表仍写「jin18 = 31 个资源」，是**陈旧文案**；实际三个文件为 full=69、jingjian=47、jin18=28（已用脚本核对，42 项名称均无重复、api 无重复）。
2. **特殊形态**：28 条名称全部带 `🎬` 前缀（其中 `🎬-爱奇艺-` 首尾带连字符、`🎬360 资源` 含空格）；**1 条纯 http**（`dyttzyapi.com` 电影天堂，api 和 detail 都是 `http://`）；**2 条非标准 api 路径**（`xinlangapi.com` 用 `xinlangapi.php`，`jinyingzy.com` 用 `/provide/vod/from/jinyingyun/at/json`）；**2 条代理包装**（`bdzy1.com`、`lovedan.net`，api 写成 `https://pz.v88.qzz.io/?url=…`，走维护者自己的 Cloudflare Worker，即仓库 homepage 那个域名）；**19/28 条的 key 不是 api 主机名**（key 只是历史标识符，不能当域名用）；无 `disabled`、无 `_comment` 字段（`_comment` 只在 full 版出现）。
3. **jin18 是 CI 自动派生的子集**：`LunaTV-config.json`（人工维护，69 条）→ 删 `_comment` 得 `jingjian.json`（47 条）→ 删 `🔞` 开头得 `jin18.json`（28 条）→ Base58 得 `jin18.txt`（已解码验证与 `jin18.json` 逐字节一致）。`jin18.json` 自身**最近一次内容变更是 2026-09-14**（`a9a7eb17`），之后仓库虽每日自动提交但再没动过它——相对主配置「停滞约 3 个月」。
4. **许可结论：仓库没有任何 LICENSE**（GitHub API `license` 字段为 `null`，`GET /repos/hafrey1/LunaTV-config/license` 返回 404）。无许可 = 默认保留所有权利、未授予复制/修改/再分发权；且 README 免责声明第六条**明文禁止未经授权在其他平台转载/再分发**，只允许「GitHub 平台内 fork 且保留本免责声明」。因此**把 `jin18.json` 原文复制或改写后放进 TakanashiRules 有明确合规风险，不建议**。CORSAPI/ 和 web-editor/ 的 README 自称 MIT，只覆盖那两块代码/编辑器，不覆盖 `jin18.json` 这份数据。
5. **MoonTVPlus 不同源、不内置**：README 明言「部署后项目为空壳项目，无内置播放源和直播源，需要自行收集」；源码里没有内置 `api_site` 默认值、也没有任何 `hafrey`/`LunaTV-config`/`jin18`/`qzz.io` 引用。它只是提供了**可消费 LunaTV-config Base58 订阅的通道**（`CONFIG_SUBSCRIPTION_URL` / 后台配置订阅 + `bs58.decode`），所以「用 hafrey 清单」在 MoonTVPlus 是**用户自填配置**，不是项目内置内容。
6. **协议特征**：仓库检测脚本和 MoonTVPlus 都不带 Referer；MoonTVPlus 固定用 Chrome 122 UA + `Accept: application/json`，仓库 `check_api.js` 用 axios 默认头。2 条代理源依赖维护者 Worker（Worker 将请求头原样转发、9s 超时）。轻量探测（见 §6）因本机网络多条超时，仅 `jinyingzy`（非标路径）、`bdzy1` 代理路径可用，`pz.v88.qzz.io?format=0&source=jin18` 返回内容与仓库一致。
7. **选源提示**：README 健康报告（2026-12-18 01:09 CST）中，这 28 条有 **4 条 0/30 全失败**（豆瓣资源、飘零资源、百度云zy、艾旦影视）却仍在 jin18 清单里（作者只在 full 级剔除 `_comment` 异常源，没有在 jin18 级剔失效源）。jin18 只能算「剔了成人源和异常源」的保守子集，**不等于可用源清单**。

---

## 1. `jin18.json` 全量解析

来源：<https://raw.githubusercontent.com/hafrey1/LunaTV-config/refs/heads/main/jin18.json>（等价于 `gh api repos/hafrey1/LunaTV-config/contents/jin18.json -H "Accept: application/vnd.github.raw"`）。

顶层结构：

```json
{ "cache_time": 7200, "api_site": { "<key>": { "name": "...", "api": "...", "detail": "..." } } }
```

- `cache_time` = `7200`（秒）；`api_site` 共 **28** 个键（按 JSON 原顺序列出）。所有条目都只有 `name`/`api`/`detail` 三个字段，无 `proxyMode`（MoonTVPlus 的扩展字段）、无 `_comment`、无 `disabled`。

### 1.1 28 条源清单表

| # | key | name | api | detail | 特殊形态 / 备注 |
|---|-----|------|-----|--------|----------------|
| 1 | `iqiyizyapi.com` | 🎬-爱奇艺- | `https://iqiyizyapi.com/api.php/provide/vod` | `https://iqiyizyapi.com` | 标准路径；key=api=detail 主机；name 首尾带 `-` |
| 2 | `dbzy.tv` | 🎬豆瓣资源 | `https://caiji.dbzy5.com/api.php/provide/vod` | `https://dbzy.tv` | key≠api 主机（`caiji.dbzy5.com`）；报告 0/30 🚨 |
| 3 | `mtzy.me` | 🎬茅台资源 | `https://caiji.maotaizy.cc/api.php/provide/vod` | `https://mtzy.me` | key≠api 主机；报告搜索栏「无结果」 |
| 4 | `wolongzyw.com` | 🎬卧龙资源 | `https://wolongzyw.com/api.php/provide/vod` | `https://wolongzyw.com` | 标准路径；报告搜索栏 ❌ |
| 5 | `ikunzy.com` | 🎬iKun资源 | `https://ikunzyapi.com/api.php/provide/vod` | `https://ikunzy.com` | key≠api 主机（`ikunzyapi.com`） |
| 6 | `dyttzyapi.com` | 🎬电影天堂 | `http://caiji.dyttzyapi.com/api.php/provide/vod` | `http://caiji.dyttzyapi.com` | **唯一 http 源**（api、detail 均明文）；key≠api、≠detail 主机 |
| 7 | `www.maoyanzy.com` | 🎬猫眼资源 | `https://api.maoyanapi.top/api.php/provide/vod` | `https://www.maoyanzy.com` | key≠api 主机（api 域 `maoyanapi.top` 与品牌名无关） |
| 8 | `cj.lzcaiji.com` | 🎬量子资源 | `https://cj.lzcaiji.com/api.php/provide/vod` | `https://cj.lzcaiji.com` | 标准路径；key 带 `cj.` 采集前缀 |
| 9 | `360zy.com` | 🎬360 资源 | `https://360zyzz.com/api.php/provide/vod` | `https://360zy.com` | name 含空格；key≠api 主机（`360zyzz.com`） |
| 10 | `jszyapi.com` | 🎬极速资源 | `https://jszyapi.com/api.php/provide/vod` | `https://jszyapi.com` | 标准路径 |
| 11 | `www.moduzy.net` | 🎬魔都资源 | `https://www.mdzyapi.com/api.php/provide/vod` | `https://www.moduzy.net` | key≠api 主机；与 #24「魔都动漫」品牌名近似 |
| 12 | `ffzyapi.com` | 🎬非凡资源 | `https://api.ffzyapi.com/api.php/provide/vod` | `https://cj.ffzyapi.com` | key≠api、≠detail 主机（api=`api.`、detail=`cj.`） |
| 13 | `bfzy.tv` | 🎬暴风资源 | `https://bfzyapi.com/api.php/provide/vod` | `https://bfzy.tv` | key≠api 主机（`bfzyapi.com`） |
| 14 | `zuida.xyz` | 🎬最大资源 | `https://api.zuidapi.com/api.php/provide/vod` | `https://zuida.xyz` | key≠api 主机；报告搜索栏「不匹配」 |
| 15 | `wujinzy.me` | 🎬无尽资源 | `https://api.wujinapi.me/api.php/provide/vod` | `https://wujinzy.com` | key≠api、≠detail 主机（detail 是 `.com`）；报告搜索栏「不匹配」 |
| 16 | `xinlangapi.com` | 🎬新浪资源 | `https://api.xinlangapi.com/xinlangapi.php/provide/vod` | `https://xinlangapi.com` | **非标准路径**：`xinlangapi.php` 而非 `api.php`；key≠api 主机 |
| 17 | `api.wwzy.tv` | 🎬旺旺资源 | `https://api.wwzy.tv/api.php/provide/vod` | `https://api.wwzy.tv` | key 即 api/detail 主机；报告搜索栏 ❌ |
| 18 | `www.subozy.com` | 🎬速播资源 | `https://subocaiji.com/api.php/provide/vod` | `https://www.subozy.com` | key≠api 主机（`subocaiji.com`） |
| 19 | `jinyingzy.com` | 🎬金鹰点播 | `https://jyzyapi.com/provide/vod/from/jinyingyun/at/json` | `https://jinyingzy.com` | **非标准路径**：`/provide/vod/from/jinyingyun/at/json`（无 `api.php`、以 `/at/json` 结尾）；key≠api 主机（`jyzyapi.com`） |
| 20 | `p2100.net` | 🎬飘零资源 | `https://p2100.net/api.php/provide/vod` | `https://p2100.net` | 标准路径；报告 0/30 🚨 |
| 21 | `api.ukuapi88.com` | 🎬U酷影视 | `https://api.ukuapi88.com/api.php/provide/vod` | `https://www.ukuzy.com` | key≠detail 主机（detail 为品牌域 `ukuzy.com`） |
| 22 | `api.guangsuapi.com` | 🎬光速资源 | `https://api.guangsuapi.com/api.php/provide/vod` | `https://api.guangsuapi.com` | 标准路径；key 即 api/detail 主机 |
| 23 | `www.hongniuzy.com` | 🎬红牛资源 | `https://www.hongniuzy2.com/api.php/provide/vod` | `https://www.hongniuzy.com` | key≠api 主机（api 走备用域 `hongniuzy2.com`） |
| 24 | `caiji.moduapi.cc` | 🎬魔都动漫 | `https://caiji.moduapi.cc/api.php/provide/vod` | `https://caiji.moduapi.cc` | 标准路径；key 即 api/detail 主机；与 #11 品牌名近似 |
| 25 | `www.ryzyw.com` | 🎬如意资源 | `https://cj.rycjapi.com/api.php/provide/vod` | `https://www.ryzyw.com` | key≠api 主机（`cj.rycjapi.com`） |
| 26 | `www.haohuazy.com` | 🎬豪华资源 | `https://hhzyapi.com/api.php/provide/vod` | `https://www.haohuazy.com` | key≠api 主机（`hhzyapi.com`） |
| 27 | `bdzy1.com` | 🎬百度云zy | `https://pz.v88.qzz.io/?url=https://api.apibdzy.com/api.php/provide/vod` | `https://bdzy1.com` | **代理包装**：外层是维护者 CF Worker `pz.v88.qzz.io`，内层 `api.apibdzy.com` 才是标准 api；key≠api 主机；报告 0/30 🚨 |
| 28 | `lovedan.net` | 🎬艾旦影视 | `https://pz.v88.qzz.io/?url=https://lovedan.net/api.php/provide/vod` | `https://lovedan.net` | **代理包装**：同上；key 是内层 api 主机（`lovedan.net`），不是外层 `qzz.io`；报告 0/30 🚨 |

### 1.2 统计口径（脚本核对结果）

| 维度 | 结果 |
|------|------|
| 源数量 | 28（`iqiyizyapi.com` … `lovedan.net`，按 JSON 原顺序） |
| 重名 / 重复 api | 无（28 个 name、28 个 api 全唯一） |
| name 带 emoji | 28/28 都是 `🎬`（U+1F3AC）前缀；无 `🔞`（成人）源 |
| name 形态异常 | `🎬-爱奇艺-`（首尾 `-`）×1；`🎬360 资源`（含空格）×1 |
| http 明文 | 1 条：`dyttzyapi.com`（api、detail 均 `http://`），其余 27 条 api/detail 全 `https://` |
| 非标准 api 路径 | 2 条：`xinlangapi.com`（`/xinlangapi.php/provide/vod`）、`jinyingzy.com`（`/provide/vod/from/jinyingyun/at/json`） |
| 代理包装 api（`?url=` 嵌套） | 2 条：`bdzy1.com`、`lovedan.net`（外层均为 `pz.v88.qzz.io`） |
| key ≠ api 主机 | 19/28 |
| key ≠ detail 主机 | 4/28：`dyttzyapi.com`、`ffzyapi.com`、`wujinzy.me`、`api.ukuapi88.com`（其余 24 条 key=detail 主机） |
| api 主机 = detail 主机 | 9/28 |
| 额外字段 | 无（全部只有 name/api/detail；无 `_comment`/`disabled`/`proxyMode`） |

**「疑似同源」判断**：

- 清单内**没有 api 完全重复**的条目，品牌前缀只在「魔都」一对上撞车：`www.moduzy.net`（魔都资源，api=`www.mdzyapi.com`）与 `caiji.moduapi.cc`（魔都动漫，api=`caiji.moduapi.cc`）。两者三级域后缀不同、健康报告各自 30/30 可用，**仅凭清单无法断定同源**，只能标「品牌名/命名近似，待实测确认是否同线路」。另注意 full 版里还有一批成对命名（最大点播/最大资源、无尽影视/无尽资源、量子影视/量子资源、旺旺短剧/旺旺资源），jin18 只保留了其中各一条。
- `pz.v88.qzz.io` 下的 2 条不是同源，只是共用同一个中转 Worker（也是仓库 homepage 与订阅服务域名）：**单点依赖维护者基础设施**，且该 Worker 同时承担订阅分发，不是普通第三方 api。
- 一批源呈现「key=品牌老域 / detail=品牌站 / api=采集子域或备用域」的 caiji 站典型三层结构（如 `ffzyapi.com`→`api.ffzyapi.com`/`cj.ffzyapi.com`、`hongniuzy.com`→`hongniuzy2.com`），说明 **key 与 name 只是稳定标识，不能从 key 推导可用主机**。

### 1.3 三个配置文件的关系与「停滞」事实

- `LunaTV-config.json`（full）：**69 条**（39 条 `🎬`、30 条 `🔞`，22 条带 `_comment`），`cache_time` 同为 7200。README 健康报告表也是 69 行（69 条全部能按 api 对上）。
- `jingjian.json`：**47 条**（= full 去掉带 `_comment` 的 22 条；其中 `🔞` 19 条）。
- `jin18.json`：**28 条**（= jingjian 去掉 `name` 以 `🔞` 开头的 19 条）。
- `jin18` 的 28 条与 `jingjian`/full 中同名 key 条目**逐字段完全相同**（脚本 diff 为空）；`jin18.txt` 用 Base58 解码后与 `jin18.json` **逐字节一致**（4643 字节）。
- CI 依据 `.github/workflows/build-check-encode.yml`：cron `0 17 * * *`（北京时间 01:00）+ `push paths: LunaTV-config.json` 触发；`jq` 两步派生 jingjian/jin18 → Node `bs58` 编码 → `node check_api.js` 测活 → `node update_readme.js` 更新 README 报告 → `github-actions[bot]` 自动 commit/push。
- `jin18.json` 的提交历史（`gh api repos/hafrey1/LunaTV-config/commits?path=jin18.json`）：最近一次变动 **2026-09-14T13:30:33Z `a9a7eb17`**（此前 09-13、07-25、06-29…），而仓库主页 HEAD 是 2026-12-17 的每日自动更新（`8993e664`，完整版报告更新到「2026-12-18 01:09 CST」）。→ **jin18.json 自 2026-09-14 起内容未变**，README 里的「31 个」文案也早于现状。

### 1.4 与作者自测健康报告对照（README，2026-12-18 01:09 CST）

- 28 条全部能在报告表里按 api 找到：**24 条 ✅（30/0，100%）+ 4 条 🚨（0/30，0.0%）**。
- 4 条 0% 仍留在 jin18：`dbzy.tv` 豆瓣资源、`p2100.net` 飘零资源、`bdzy1.com` 百度云zy、`lovedan.net` 艾旦影视。其中后两条正是走 `pz.v88.qzz.io` 代理的条目——但见 §6，实测代理路径当前可用，报告更可能是**直连测活**得出的 0%，不能直接等同于「源已死」。
- 「搜索功能」列非 ✅ 的 9 条：豆瓣(❌)、茅台(无结果)、卧龙(❌)、最大(不匹配)、无尽(不匹配)、旺旺(❌)、飘零(❌)、百度云zy(❌)、艾旦(❌)。搜索列的口径在 `check_api.js` 里是 `?wd=<关键字>` 且要求返回列表含关键字；标注说明「✅/❌/无结果/不匹配」不等于源不可播，只影响搜索型体验。

---

## 2. `hafrey1/LunaTV-config` 仓库合规核查

### 2.1 仓库基本情况（`gh api repos/hafrey1/LunaTV-config`）

| 字段 | 值 |
|------|-----|
| description | 「MoonTV/LunaTV源配置，每日自动检测API状态，可在CF部署CORSAPI中转被墙API，本人提供的CORSAPI仅为测试使用，请勿滥用！」 |
| homepage | `https://pz.v88.qzz.io` |
| default_branch / 创建 / 最近 push | `main` / 2025-06-05 / 2026-12-17T17:09:24Z |
| stars / forks / open issues | 4731 / 1726 / 1 |
| **license** | **`null`（无）**；`/repos/hafrey1/LunaTV-config/license` → 404 Not Found |
| contributors | `hafrey1`（831 commits）、`github-actions[bot]`（1648） |

目录树（根，22 个文件/目录）：`README.md`、`LunaTV-config.json/.txt`、`jingjian.json/.txt`、`jin18.json/.txt`、`report.md`（420 KB 历史报告）、`check_api.js`、`config.js`、`update_readme.js`、`package.json`、`CORSAPI/`（`README.md`、`_worker.js`）、`web-editor/`（配置编辑器，部署到 GitHub Pages）、`.github/workflows/{Fork-sync.yml,build-check-encode.yml,pages.yml}`。**没有** `LICENSE`、`COPYING`、`CONTRIBUTING`、`CODE_OF_CONDUCT`、`.github/ISSUE_TEMPLATE`。

### 2.2 有没有许可？——没有

- 根目录没有任何 LICENSE 文件；GitHub 仓库元数据 `license: null`；license API 404。
- 唯一两处「许可」字样在子目录 README：
  - `CORSAPI/README.md` 第 252-254 行：「## 📄 许可证 / MIT License - 自由使用、修改和分发」；
  - `web-editor/README.md` 第 81-83 行：「## 📄 许可证 / MIT License」。
  这两处只能解读为作者对 **Worker 代理脚本 / 网页编辑器代码** 的 MIT 声明；`jin18.json`（根目录数据/源清单）不在其列，且根 README 的总免责声明未提 MIT。
- 取而代之的是一份很长的 **README「免责声明」**（第 434-527 行），关键条款原文：
  - 二.1「本仓库主要提供 MoonTV / LunaTV 等相关项目的源配置、订阅定义或配置示例，内容均整理自互联网公开信息。」；二.2「**仅用于学习、测试与技术研究目的**」；二.4「除非另有明确书面声明，本仓库 **不授予任何商业使用许可**。」
  - 六.1「未经维护者明确授权，**禁止以任何形式在其他平台、网站、公众号、自媒体或镜像站点转载、发布或再分发本仓库内容**。」
  - 六.2「**允许在 GitHub 平台内出于学习和研究目的进行 fork，但须保留本免责声明且不得改变仓库性质或用途。**」
  - 五.1「MoonTV、LunaTV 及任何在本仓库中提及的第三方软件、硬件、服务或项目，均 **与本仓库不存在任何隶属、合作、授权或背书关系**。」
  - 八.1「本仓库内容仅供 **临时学习与研究参考**」；九.1「本仓库内容 **不建议在中国大陆地区使用**，尤其是在相关应用或配置可能违反当地法律法规的情形下。」
  - 开头：「任何以任何形式访问、使用、复制、修改或分发本仓库内容的行为，均视为已阅读并同意本免责声明的全部条款。」
- 其他配置与贡献方式：`LunaTV-config.json` 是唯一数据源，贡献者要么直接改它提 PR，要么用 `https://hafrey1.github.io/LunaTV-config`（web-editor，带 GitHub Token 直接在页面里读写仓库）；issues 里有「请求添加源」类（#43、#64、#74 等），PR 历史上存在（#67-#75 均 CLOSED）。**没有任何正式贡献协议/CLA 或授权文件**。另注意仓库当前有 1 个未关闭 issue **#76**（2026-12-17）：「web-editor tree view renders JSON keys and values with innerHTML without escaping - malicious config file steals the stored GitHub PAT」——即 web-editor 有 XSS 风险、会泄露填进去的 GitHub PAT，若有人打算用这个编辑器改配置要当心。

### 2.3 复制 / 改编进 TakanashiRules 的版权边界（通行理解，非法律意见）

1. **默认版权**：无 LICENSE 不等于「公共领域」。按《伯尔尼公约》/中国《著作权法》，作品完成后权利默认归作者所有，**未授予许可 = 保留全部权利**。GitHub 服务条款只给予 GitHub「在平台内展示与 fork」的有限许可，不构成对外再分发授权。
2. **README 明文加重了限制**：六.1 直接禁止「在其他平台…转载、发布或再分发本仓库内容」，六.2 唯一放行的路径是「**GitHub 平台内 fork 且保留本免责声明**」。把 `jin18.json` 复制到另一个仓库（`ShiroRikka/TakanashiRules`）不是对原仓库 fork，而是「搬到另一个仓库再分发」；即便在 GitHub 内、即便保留署名，也只在「fork」一途上有明示许可，**copy 不在此列**。
3. **哪些东西可能不受版权保护、哪些可能受保护**：
   - 单个事实（域名、`https://…/api.php/provide/vod` 之类 URL、某站是否有成人内容）通常属于事实信息，不受著作权保护；
   - 但 **对源的选择与编排（compilation / 汇编）** 可能作为汇编作品受保护；`name` 字段（尤其全部带 `🎬` 前缀、`🎬-爱奇艺-` 这样的命名格式）是作者带表达性的编排结果，不只是事实；
   - 所以「只取 28 条域名/URL 事实、自行重新实测、自行命名、自行排序、自己写结构」与「把原清单连同 name 和筛选口径一并搬走」在法律观感上差别很大；后者风险明显更高，前者仍需注意不要复刻原始编排与命名。
4. **叠加的非版权风险**（对「选源」更现实）：
   - 源本身是第三方影视采集站（苹果 CMS V10 API），是否合法合规、是否稳定、是否含侵权内容与上游站点有关；仓库免责声明九也自称「不建议在中国大陆地区使用」。把这类清单固化进自己的仓库，等于为一个可能侵权的数据源做背书，与许可问题无关但更难自证清白。
   - 仓库二.4「不授予任何商业使用许可」——若 FreeTV/TakanashiRules 未来有任何商业化（赞助、付费、附加服务），直接冲突。
   - 维护者对自己仓库与 MoonTV/LunaTV 的关系做了「无隶属/合作/授权/背书」切割（五.1），引用时不能暗示官方关系。
5. **可操作的选项（按干净程度排序）**：
   - **A（最稳，推荐）：不内置 hafrey 的清单**。learning 自 MoonTVPlus「空壳 + 用户自填配置/订阅」的模式：TakanashiRules 只定格式与治理，初始源由用户提供；或运行时按用户填写的订阅地址拉取（不把内容落进自己的仓库）。
   - **B：向维护者拿明确授权**（issue / PR 留言或邮件均可，仓库 issue 有互动记录），取得书面同意后再引用，并在文件头保留「原仓库链接 + 免责声明 + 不商用」；即便如此，上游源本身的合规风险仍在。
   - **C：自建独立清单**。只参考「28 条里有哪些常见站」的事实层面，独立实测、独立命名、独立筛选；不复用 `_comment`/`🎬` 命名体系、不复刻原 28 条的选择结果。工作量更大，但衍生作品风险最低。
   - **D（不建议）：fork 整个 LunaTV-config**。满足六.2 的形式，但 fork 出来仍是别人的仓库姓氏、且其中含成人源与完整 69 条，与「TakanashiRules 治理」目标相悖。
   - 若最终采用 A 但需要给用户一个现成入口：可以只在文档里**指向** `https://raw.githubusercontent.com/hafrey1/LunaTV-config/refs/heads/main/jin18.txt` 或 `https://pz.v88.qzz.io?format=2&source=jin18` 作为「第三方订阅示例」，注明来源、非官方背书、不随仓库分发内容，并提示其 §九  jurisdictions 与失效风险。
   - 无论哪个选项，TakanashiRules 都应保留自己的 LICENSE/来源说明，明确「不隶属于 hafrey1/LunaTV-config、MoonTV、LunaTV」。

---

## 3. 对照 `mtvpls/MoonTVPlus` 的默认源 / 配置来源

### 3.1 仓库侧事实

- 元数据：`license` = `{key: other, name: Other, spdx_id: NOASSERTION}`；`LICENSE` 文件实际文本开头为 **Creative Commons Attribution-NonCommercial-ShareAlike 4.0 International（CC BY-NC-SA 4.0）**（20848 字节）。按 2026-12-02 的 HEAD `a9f08797`。
- README（40218 字节）第 430-433 行：「## 配置文件 / **完成部署后为空壳应用，无播放源**，需要站长在管理后台的配置文件设置中填写配置文件，本版本已不支持无数据库运行。」第 52 行同样写「部署后项目为空壳项目，无内置播放源和直播源，需要自行收集」。
- 仓库内没有 `config.json` 默认源文件：`git trees` 里不存在根目录的 `config.json`/`api_site` 数据文件；`src/app/api/admin/config_file/route.ts`、`src/lib/config.ts`、`src/lib/config-subscription.ts`、`src/app/api/admin/config_subscription/fetch/route.ts`、`docker-entrypoint.sh`、`.env.edgeone.example` 等全部检索，**没有** `hafrey`、`jin18`、`LunaTV-config`、`qzz.io` 字样（`gh search code --repo mtvpls/MoonTVPlus` 对这三词也无返回，但为避免受代码搜索权限影响，结论以对上述可下载文件的全文检索为准）。CHANGELOG 同样无上述关键字。
- `src/lib/config.ts`（45615 字节）内出现的外链只有 TMDB 图片基址、弹幕 API 默认值、bangumi、localhost 等，**没有任何默认 `api_site` 条目**。

### 3.2 它接受什么格式（与 LunaTV-config 的接口关系）

`src/lib/config.ts` 的 `ConfigFileStruct`：

```ts
interface ConfigFileStruct {
  cache_time?: number;
  api_site?: { [key: string]: ApiSite };
  custom_category?: { name?: string; type: 'movie' | 'tv'; query: string }[];
  lives?: { [key: string]: LiveCfg };
  special_source_apis?: string[];
  specialSourceApis?: string[];
}
export interface ApiSite {
  key: string; api: string; name: string; detail?: string; proxyMode?: boolean;
}
```

- 与 `jin18.json` 的 `cache_time` + `api_site{name,api,detail}` **结构兼容**（`key` 由对象 key 注入）；MoonTVPlus 多出 `proxyMode`（每源代理开关，`downstream.ts` 里 `proxyMode: apiSite.proxyMode || false`，未提供时默认 false）。
- 配置注入通道（README 环境变量表 + `getInitConfig` 源码）：
  - 后台配置文件文本框（`ConfigFile`，JSON 文本）——手动粘贴即「站长自填」；
  - `INIT_CONFIG`：完整 JSON 字符串；
  - `CONFIG_SUBSCRIPTION_URL`：**「配置订阅 URL（Base58 编码的配置文件地址，优先级高于 INIT_CONFIG）」**，`src/lib/config.ts` 里 `fetch` 后 `bs58.decode` → `TextDecoder` → 当作 `ConfigFile`；
  - `CONFIG_SUBSCRIPTION_PROXY`：拉订阅用的 HTTP 代理；
  - 后台还有 `/api/admin/config_subscription/fetch`（仅站长），同样先 `fetch` 再 `bs58.decode`——拉取失败/解码失败会报错。
- 由此可得：**MoonTVPlus 的「配置订阅」就是为 MoonTV/LunaTV 社区的 Base58 订阅格式设计的**，可直接填 `https://raw.githubusercontent.com/hafrey1/LunaTV-config/refs/heads/main/jin18.txt` 或 `https://pz.v88.qzz.io?format=2&source=jin18`（二者内容相同，后者实测 0.9s 返回、与仓库 `jin18.json` 完全一致，见 §6）。这是**用户配置行为**，MoonTVPlus 项目本身不分发、也不内置 hafrey 清单，更没有「清洗上游清单」的步骤。

### 3.3 它有没有「清洗 / 过滤 / 补充字段」

- **没有对上游清单的清洗/过滤**：它没有内置清单，自然没有「剔除失效源/成人源/去 emoji」这类逻辑。用户粘进来的 `api_site` 原样进入 `adminConfig.SourceConfig`（`refineConfig()`：`Object.entries(fileConfig.api_site)` → push `{key, name, api, detail, from:'config', disabled:false}`），`ConfigFile` 原文也保留；JSON 解析失败则退化为空对象（`cfgFile = {} as ConfigFileStruct`）。未知字段（如 hafrey 的 `_comment`）不属于 `ApiSite`，被忽略但不报错；`🎬` emoji 名称原样展示。
- **补充的字段/机制**：`ApiSite.proxyMode`（每源代理播放）、`special_source_apis`（特殊源 api 列表，MoonTVPlus 自有的「special source」体系）、`lives` 直播源、`custom_category` 自定义分类、`SourceConfig` 的 `from/disabled` 来源追踪（`from:'config'` 表示来自配置文件，用户还可在后台增删——`getAvailableApiSites` 会按 `enabledApis` 等过滤）。这些是 MoonTVPlus 自己的源模型扩展，不是对 hafrey 清单的加工。
- 请求侧：`src/lib/config.ts` 的 `API_CONFIG.search/detail.headers` 固定 `User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) … Chrome/122.0.0.0 Safari/537.36` + `Accept: application/json`；`src/lib/downstream.ts` 的搜索/详情/播放地址请求都用这套头，路径拼接是 `${apiSite.api}${API_CONFIG.detail.path}${id}` / `api + '?ac=videolist&wd=' + encodeURIComponent(query)`，即假设 api 值可以直接接 `?ac=videolist…`（与 hafrey 清单里 26 条标准源相符；2 条代理包装源靠 `?url=…?…` 的双问号形式仍能被 Worker 正则吃下，见 §6）。
- 结论一句话：**MoonTVPlus 的「初始源」来自用户/站长，不是项目内置；它与 LunaTV-config 是「格式兼容的消费方」，不是「同源分发方」，也不提供任何已清洗/已获授权的替代清单。** 对 FreeTV 的启示是：拿 MoonTVPlus 做不到「合规参照」——它自己也是空壳+用户自填；但它那套 `CONFIG_SUBSCRIPTION_URL(Base58) + 空壳` 的产品做法值得借鉴。

---

## 4. 协议特征（UA / Referer / 特殊 URL 处理）

### 4.1 来自仓库与源码的证据

| 证据 | 内容 |
|------|------|
| `check_api.js`（作者测活脚本） | `axios.get(url, { timeout: TIMEOUT_MS })`，**不设自定义 UA/Referer**；搜索测活 `selSearch = `${api}?wd=${encodeURIComponent(keyword)}``；只认 `res.status===200` 且 `res.data.list` 非空、含关键字。说明作者认为这些源在「默认 Node axios 头」下即可访问。 |
| `README.md`（功能更新） | 「🌐 被墙资源自动中转：为受限 API 提供 CF Worker 中转能力」；`jin18.json` 中 2 条 `pz.v88.qzz.io/?url=…` 即该中转入场券。 |
| `CORSAPI/_worker.js` | `handleProxyRequest`：`new Request(targetURL, { headers: request.headers })`——**客户端请求头原样透传**，不注入 UA/Referer；加 `Access-Control-Allow-Origin: *`（`CORS_HEADERS`）；9s abort；URL 解析用 `request.url.match(/[?&]url=([^&]+(?:&.*)?)/)` 再 `decodeURIComponent`，因此 `?url=https://x/api.php/provide/vod?ac=videolist&wd=…` 这种「第二个问号」的朴素拼接也能被正确取成目标 URL；有自调用循环保护（`targetUrlParam.startsWith(currentOrigin)` → 400）。 |
| `config.js`（仓库里遗留的 LibreTV 前端配置） | 与 `jin18.json` 无关（`API_SITES` 是另一套、含 `tyyszy` 等不在 jin18 的源，且不含 `jin18/api_site` 字样）；仅其 `API_CONFIG` 用 Chrome UA + `Accept: application/json`，无 Referer，可作「社区通行头」的旁证。 |
| `MoonTVPlus src/lib/config.ts` | 见 §3.3：固定 Chrome 122 UA + `Accept: application/json`，**无 Referer**；每源可选 `proxyMode`。 |
| `jin18.json` 本身 | 没有任何 `ua`/`header`/`referer` 字段（对比：MoonTVPlus 的 `lives` 结构才有 `ua` 字段；苹果 CMS 源定义里没有）。 |

**推论**：从仓库与两个客户端源码看，**没有任何证据表明这些源要求特定 UA、Referer 或 Cookie**；通行做法就是浏览器 UA + `Accept: application/json`（或不设头），URL 处理上唯一特殊的是 2 条 `?url=` 代理包装源（需要客户端容忍「api 值本身已带查询串」以及其中可能的第二个 `?`；MoonTVPlus 的直接字符串拼接 + 作者 Worker 的宽松正则恰好能配合，但其他客户端若用 `new URL(api).searchParams.set(...)` 方式拼参会把 `ac=videolist` 加到 Worker 外层而非内层，导致代理失效——这是一个**真实的客户端兼容陷阱**，做 App 源模型时必须显式处理）。「被墙自动中转」说明部分源在特定网络下直连不可用、依赖 `pz.v88.qzz.io` 这个第三方 Worker（稳定性、隐私、合规都不可控）。

### 4.2 轻量网络探测（可选，仅作参考）

> 时间：**2026-12-18T16:35:54Z（北京时间 2026-12-19 00:35）**，`curl -sS -m 8`，本机网络环境；每个源只测一次 `?ac=videolist&wd=斗罗大陆`（URL 编码）。**受本机网络/地区影响很大，不构成对源可用性的结论。**

| 源（代表形态） | 请求头 | 结果 |
|----------------|--------|------|
| `iqiyizyapi.com`（标准 https） | curl 默认 UA（第 1 次）/ Chrome 122 UA + Accept json（第 2 次） | 两次都 8s 连接超时（`curl: (28)`，0 字节）；**不能据此判断是 UA 还是网络** |
| `dyttzyapi.com`（唯一 http 源） | Chrome UA | 8s 超时，0 字节 |
| `jinyingzy.com`（非标路径 `/provide/vod/from/jinyingyun/at/json`） | Chrome UA | **200，2.21s，115712 字节**，合法苹果 CMS JSON（`code:1, page:1, pagecount:2, total:22, list` 22 条；响应体为 GBK 编码，终端看是乱码属正常） |
| `xinlangapi.com`（非标 `xinlangapi.php`） | Chrome UA | 8s 超时（注：该次 curl 失败后 `probe_body.tmp` 里残留的是上一个探针的内容，不能算作它的返回） |
| `bdzy1.com`（`pz.v88.qzz.io/?url=https://api.apibdzy.com/api.php/provide/vod` + 朴素 `?ac=…&wd=…`） | Chrome UA | **200，2.46s，72611 字节**，合法 JSON（`code:1, page:1, pagecount:1, total:13`）；**与 README 报告里的 0/30 相反** |
| `lovedan.net`（同款代理包装） | Chrome UA | HTTP 200 已返回 26538 字节（`code:1, pagecount:3, total:43`）但 8s 内传输未完成（慢，`curl: (28)` 在收完全部前触发） |
| 追加：订阅端点 `https://pz.v88.qzz.io?format=0&source=jin18` | curl 默认 | **200，0.92s，3650 字节**，解析后与仓库 `jin18.json` **完全相等（28 条）** |

**读法**：
- 本机对多数目标超时（连 `iqiyizyapi` 这种报告 30/30 的源都连不上），更像本机网络出口被这些站或中间链路限制，**不能**据此说「源挂了」；反过来，`jinyingzy`/`bdzy1` 能通，说明非标路径与 `?url=` 代理拼接确实是客户端可直接用的形态。
- 两个代理源在作者自测报告里显示 0/30，但实测代理路径可返回数据：**报告是直连测活口径**，代理包装的条目直连必然失败。作者没在 jin18 里解释这点，下游标注时要注意「0% 不等于不可用」。
- 没有做「带 Referer vs 不带」的对照探测（仓库与客户端源码都不带 Referer，已足够说明协议层无需 Referer）；UA 对照只对 `iqiyizyapi` 做了，但因网络超时得不出结论。**结论标注为：UA/Referer 需求未实测确证，源码证据显示不需要特殊头**。

---

## 5. 对三个下游定稿 ticket 的事实供给（摘要）

**「定稿规则文件格式与 App 源模型」**
- 事实格式：`{"cache_time": <int 秒>, "api_site": {"<key>": {"name": str, "api": url, "detail": url}}}`；`cache_time` 在这三份配置里恒为 7200。
- `key` 是**标识符而非主机**（19/28 的 key≠api 主机；4/28 的 key≠detail 主机），要求「小写字母/数字」的约束只出现在 MoonTVPlus README 的配置说明里，hafrey 清单的 key 实为域名（含 `.`、`-`、数字，如 `iqiyizyapi.com`、`www.haohuazy.com`、`bdzy1.com`），**若自家格式沿用 key，需允许 `[a-z0-9.-]` 并保证唯一**（28 条唯一）。
- `api` 不能假设一律是 `…/api.php/provide/vod`：存在 `xinlangapi.php`、`/provide/vod/from/…/at/json`、以及已经带 `?url=…` 的代理 URL；客户端拼参必须「追加查询参数」而不是「假设无查询串」。
- `detail` 可能是品牌主页（与 api 主机不同，4 条）——参考 MoonTVPlus README 的定义：「（可选）部分无法通过 API 获取剧集详情的站点，需要提供网页详情根 URL，用于爬取」。
- 源模型可参考但不照搬的扩展字段：MoonTVPlus 的 `proxyMode`（bool）、`from/disabled`、`special_source_apis`、`lives[].ua`（说明真实需求里 UA 字段是给直播源用的，点播源无 UA 字段）。
- 名称带 emoji、首尾连字符、空格都存在，若 App 做展示/搜索/排序需按纯文本 name 处理（不要用 name 做 key；不要假设 name 唯一——这份是唯一的，但原 full 版历史上出现过同站双条目命名，且 full 版带 `🔞` 前缀的命名体系说明 name 是可变的展示值）。

**「定稿 TakanashiRules 仓库结构与治理」**
- hafrey 的治理是「单人维护 + Actions 机器人 + 网页编辑器 + issue 求源」：no LICENSE、README 免责声明代替许可、无 CONTRIBUTING/ISSUE_TEMPLATE、CI 直接向 main push。**不是可以照抄的许可证模板**；若 TakanashiRules 要收社区源，至少明确 LICENSE、来源标注、免责声明与内容审核边界（不收录侵权/违规源、不内置第三方版权内容），并在贡献指南里要求「源由贡献者自行实测，附来源 URL 与核查日期」。
- 其 web-editor 有未修复的 #76（XSS 偷 GitHub PAT）——说明「自带编辑器的规则仓库」需要考虑编辑器不执行未转义 JSON 内容、不用长期 PAT 等安全基线。

**「定稿初始规则内容与选源策略」**
- jin18 的结构化事实：28 条，全部非成人，24 条在作者 2026-12-18 报告里 30/30；4 条 0/30（豆瓣、飘零、百度云zy、艾旦）；2 条依赖维护者 Worker；2 条非标准路径；1 条 http 明文；9 条搜索列非 ✅。
- 时效：`jin18.json` 自 2026-09-14 未变；作者健康报告每日更新到 2026-12-18，而报告里 69 条是含 30 条成人源的全量；**不能把 jin18 当「今天有效的清单」**。
- 许可：无许可 + 明禁再分发 → **不能直接内置**；只能走「独立实测自建」「向维护者要授权」「空壳+用户自填订阅」三条路（见 §2.3 的 A/B/C/D）。
- 若只选少量源做初始体验：优先标准 https 路径、非代理包装、近 30 天报告 30/30 且搜索 ✅ 的条目（如 `iqiyizyapi.com`、`ikunzy.com`、`cj.lzcaiji.com`、`360zy.com`、`jszyapi.com`、`www.moduzy.net`、`ffzyapi.com`、`bfzy.tv`、`www.maoyanzy.com`、`xinlangapi.com`、`www.hongniuzy.com`、`caiji.moduapi.cc`、`www.haohuazy.com` 等，具体仍以自家实测为准），并避开 `dyttzyapi`（http）与两条 `pz.v88.qzz.io` 包装（第三方单点）；这属于**事实性参考**，落地清单请自行实测与命名。

---

## 6. 证据链接

**LunaTV-config（pin 到 HEAD `8993e664`）**
- 仓库：<https://github.com/hafrey1/LunaTV-config>（`gh api repos/hafrey1/LunaTV-config`：`license: null`、homepage `https://pz.v88.qzz.io`）
- `jin18.json`：<https://github.com/hafrey1/LunaTV-config/blob/8993e6640eb7a79982d042fbb33fb2c976e963d5/jin18.json>（raw：<https://raw.githubusercontent.com/hafrey1/LunaTV-config/8993e6640eb7a79982d042fbb33fb2c976e963d5/jin18.json>）
- `jin18.txt`（Base58）：<https://raw.githubusercontent.com/hafrey1/LunaTV-config/8993e6640eb7a79982d042fbb33fb2c976e963d5/jin18.txt>
- `LunaTV-config.json` / `jingjian.json`：同目录
- README（含免责声明 434-527 行、健康报告 343-430 行）：<https://github.com/hafrey1/LunaTV-config/blob/8993e6640eb7a79982d042fbb33fb2c976e963d5/README.md>
- CI 生成逻辑：<https://github.com/hafrey1/LunaTV-config/blob/8993e6640eb7a79982d042fbb33fb2c976e963d5/.github/workflows/build-check-encode.yml>
- 测活脚本：<https://github.com/hafrey1/LunaTV-config/blob/8993e6640eb7a79982d042fbb33fb2c976e963d5/check_api.js>
- Worker：<https://github.com/hafrey1/LunaTV-config/blob/8993e6640eb7a79982d042fbb33fb2c976e963d5/CORSAPI/_worker.js>；`CORSAPI/README.md`（自称 MIT）/ `web-editor/README.md`（自称 MIT）
- `jin18.json` 提交历史（截至 2026-09-14）：<https://github.com/hafrey1/LunaTV-config/commits/main/jin18.json>
- 安全 issue #76：<https://github.com/hafrey1/LunaTV-config/issues/76>
- license API 404：`gh api repos/hafrey1/LunaTV-config/license`

**MoonTVPlus（HEAD `a9f08797`）**
- 仓库：<https://github.com/mtvpls/MoonTVPlus>（`LICENSE` = CC BY-NC-SA 4.0，GitHub 字段 `other/NOASSERTION`）
- README 配置文件节：<https://github.com/mtvpls/MoonTVPlus/blob/a9f0879791e895b24bf1f8baca0b8ae1cca4fac9/README.md>（第 430 行起；第 52 行「空壳」；第 530-532 行 `INIT_CONFIG`/`CONFIG_SUBSCRIPTION_URL`/`CONFIG_SUBSCRIPTION_PROXY`）
- 源模型：<https://github.com/mtvpls/MoonTVPlus/blob/a9f0879791e895b24bf1f8baca0b8ae1cca4fac9/src/lib/config.ts>（`ApiSite`、`ConfigFileStruct`、`API_CONFIG` 头、`getInitConfig` 里 `bs58.decode`）
- 拉订阅与解码：<https://github.com/mtvpls/MoonTVPlus/blob/a9f0879791e895b24bf1f8baca0b8ae1cca4fac9/src/app/api/admin/config_subscription/fetch/route.ts>、`src/lib/config-subscription.ts`
- 请求头使用：<https://github.com/mtvpls/MoonTVPlus/blob/a9f0879791e895b24bf1f8baca0b8ae1cca4fac9/src/lib/downstream.ts>（`proxyMode: apiSite.proxyMode || false`）

---

## 7. 局限性

- 网络探测只覆盖 6 个地址 + 1 个订阅端点，均为单次 GET、8s 超时、受本机网络影响；多条超时无法区分「被墙/地域限制/源失效/UA 问题」，未做 Referer 对照、未做空 `wd` 或详情/播放地址探测，未对 28 条逐条实测。
- 对 MoonTVPlus 的 `gh search code` 无返回，全仓检索结论基于对 `config.ts`、`README.md`、`CHANGELOG`、`docker-entrypoint.sh`、`.env.edgeone.example`、`config-subscription.ts`、`downstream.ts`、订阅路由等可下载文件的 grep，未下载整仓全部源码。
- 「疑似同源」（魔都两条）未做 Whois/IP/证书/响应指纹比对，只作标注。
- 许可分析是工程侧通行理解，不构成法律意见；如 TakanashiRules 打算直接复用 hafrey 的清单，请让项目负责人走 §2.3 的 B（取得书面授权）或 A/C。
- 本调研未修改仓库任何文件、未执行 git 操作、未向 GitHub 发布任何内容；用于解析的临时文件在 `C:\Users\shiro\AppData\Local\Temp\wf2-out\_tmp_jin18\`（`jin18.json`、`README.md`、脚本等），可按需清理。

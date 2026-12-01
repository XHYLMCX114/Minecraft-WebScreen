# WebScreen

![Paper](https://img.shields.io/badge/Paper-1.21.11-blue)
![Java](https://img.shields.io/badge/Java-21-orange)
![License](https://img.shields.io/badge/License-MIT-green)
![Build](https://github.com/XHYLMCX114/Minecraft-WebScreen/actions/workflows/build.yml/badge.svg)

**Render real web pages inside vanilla Minecraft — no client mod, no resource pack.**

WebScreen is a Paper 1.21.11 plugin that runs a headless Edge/Chrome on the server, captures the page, converts each frame to vanilla map colors, and tiles the result across invisible item frames. Players can watch and interact using their crosshair, clicks, and commands.

在 Paper 1.21.11 服务器内创建“网页屏幕”：服务器用无头 Edge/Chrome 打开网页，把画面逐帧渲染到原版地图，再放进物品展示框。客户端不需要安装 Mod，也不需要资源包，只要原版 1.21.11 客户端即可观看。

> **先说清楚能力边界**
>
> 原版客户端没有可编程的网页视图。本插件能做到的是“服务器端浏览器截图 → 地图像素 → 物品展示框”，因此：
>
> - 网页画面是 **128×128 像素/格** 的地图画面，默认 **4×3 格 = 512×384 像素**，每秒约 4 帧；适合网页、文档、监控面板、控制台、信息屏，不适合高帧率视频或 3D 游戏。
> - 交互不是完整的鼠标键盘：玩家用 **准星瞄准 + 左/右键点击**，用 **命令输入文字、按键、滚动和导航**。这是不装 Mod 的前提下能做到的最大程度。
> - 没有声音；网页中的音频会被静音。
> - 服务器必须安装 **Microsoft Edge 或 Google Chrome**（Windows Server 一般自带 Edge；没有就装一个），并且能访问目标网页。
> - 只建议给可信玩家 OP。网页 JavaScript 运行在服务器上，恶意的网页/浏览器漏洞可能影响服务器；默认还禁止访问 localhost/局域网地址。

**Status:** tested on Paper 1.21.11-132, Java 21, Microsoft Edge 157 (Windows). Unit tests: 5 passing. Current release: **1.2.0**.

- Download: [latest release](https://github.com/XHYLMCX114/Minecraft-WebScreen/releases/latest)
- Source: [github.com/XHYLMCX114/Minecraft-WebScreen](https://github.com/XHYLMCX114/Minecraft-WebScreen)
- Clone: `git clone https://github.com/XHYLMCX114/Minecraft-WebScreen.git`

---

## 1. 原理

```
Paper 插件
  └─ 无头 Edge/Chrome（CDP 远程调试）
       └─ 每个屏幕一个隔离 BrowserContext + Page
            ├─ JPEG 截图（512×384）
            ├─ 按地图调色板量化（5-bit LUT）
            ├─ 切成 12 张 128×128 地图
            └─ 发送 MapItemDataPacket

物品展示框（不可见、固定、无敌）
  └─ 12 张 Filled Map，拼成 4×3 屏幕

玩家准星
  └─ 射线与屏幕平面求交 → 像素坐标 → CDP 鼠标事件
```

不使用 Playwright/Selenium/协议库；只依赖 JDK 的 `java.net.http.WebSocket` 和 Gson，插件体积约 400 KB。

---

## 2. 环境要求

| 项目 | 要求 |
|---|---|
| 服务端 | Paper 1.21.11（构建号 132 实测通过） |
| Java | 21 |
| 浏览器 | Microsoft Edge 或 Google Chrome（Windows/Linux/macOS） |
| 客户端 | 原版 1.21.11，无需 Mod/资源包 |
| 内存 | 服务器建议至少 2 GB 空闲；浏览器本身约 200–500 MB |

Windows 下会自动查找：

```
C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe
C:\Program Files\Microsoft\Edge\Application\msedge.exe
C:\Program Files\Google\Chrome\Application\chrome.exe
C:\Program Files (x86)\Google\Chrome\Application\chrome.exe
%LOCALAPPDATA%\...\msedge.exe / chrome.exe
```

找不到时可在 `config.yml` 的 `browser.executable` 写绝对路径，或设置环境变量 `WEBSCREEN_BROWSER`。

---

## 3. 构建与安装

```powershell
# 需要 JDK 21 和 Maven
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
mvn -DskipTests package
```

产物：

```
target/WebScreen-1.2.0.jar
```

安装：

1. 把 jar 放进服务器的 `plugins/`。
2. 启动一次服务器，生成 `plugins/WebScreen/config.yml`。
3. 按需修改配置（浏览器路径、FPS、尺寸、私网访问等）。
4. 执行 `/ws help`。

> 如果服务器以 Windows 服务方式运行，请确保运行服务的账户能启动 Edge/Chrome，并且该账户对 `plugins/WebScreen/browser-profile` 有写权限。

启动时控制台会打印类似：

```text
[WebScreen] ==================================================
[WebScreen]   WebScreen v1.2.0  |  Vanilla web screens
[WebScreen]   Authors: XHYLMCX114, DeepSeek
[WebScreen]   Server: Paper 1.21.11  |  Java 21.0.9
[WebScreen]   Commands: /webscreen help   |   Docs: README.md
[WebScreen] ==================================================
```

游戏内也可以用 `/ws about` 查看同样的信息。

### 地图数据与清理（1.2.0）

1.2.0 起，WebScreen 的地图是**内存临时地图**：

- 每张地图仍然是真实的 `MapView`，但创建后会立即从 Paper 的 `DataStorage` 缓存中移除，并删除对应的 `world/data/map_<id>.dat`；
- 屏幕显示只依赖内存中的 `MapView`，不需要磁盘上的地图数据；
- 删除屏幕、关闭服务器时会再次清理；
- 因此正常创建/删除屏幕**不会在 `world/data` 留下 `map_*.dat`**；
- 服务器重启后，`screens.yml` 里的旧地图 ID 已不存在，插件会自动创建新地图并重新绑定展示框。旧 ID 不会被复用，也不影响原有地图。

关于原版地图丢失：

- `Bukkit.createMap()` 总是分配**全新的地图 ID**，不会复用或覆盖已有玩家地图；
- 清理只针对 `screens.yml` 中登记为 WebScreen 屏幕的地图 ID；
- 不要把原版地图的 ID 手动填进 `screens.yml` 的 `map-ids`，否则插件会把它当作屏幕地图清理。

升级后可以执行一次：

```text
/ws cleanupmaps
```

清理当前屏幕在旧版本中已经写出的地图 `.dat`（屏幕会继续正常显示）。旧版本中**已经删除的屏幕**留下的孤立 `map_*.dat` 无法安全自动识别；如确认没有原版地图使用这些 ID，备份 `world/data` 后手动删除即可。

> 该清理使用 Paper 1.21.11 的服务端内部结构（反射）。如果未来 Paper 改变结构，插件会在日志中警告并退回“不删除”的安全行为，不会误删地图。

---

## 4. 快速开始

站在一面**竖直、连续、前方为空气**的墙前（10 格内），面向墙：

```
/ws create lobby https://example.com 4 3
```

- `lobby` 是屏幕名；
- `https://example.com` 是网址；
- `4 3` 是宽×高（格），省略则用配置里的 4×3。

创建成功后，物品展示框会自动出现并显示网页。准星瞄准网页：

- **左键**：网页左键点击（链接、按钮）；
- **右键**：网页右键（可能弹出网页自己的右键菜单）；
- **输入文字**：先用左键点一下网页输入框，然后：
  ```
  /ws type lobby 你好 world
  /ws key lobby enter
  ```
- **滚动**：
  ```
  /ws scroll lobby down 5
  /ws scroll lobby up 3
  ```
- **导航**：
  ```
  /ws goto lobby https://example.com
  /ws back lobby
  /ws forward lobby
  /ws reload lobby
  ```

### 页内跳转 / 点击视频

默认会把以下两种“新窗口”行为改成**当前屏幕内跳转**：

- `<a target="_blank">` 链接；
- JavaScript `window.open(url)`。

所以像 bilibili 首页点击视频卡片（它本身是 `target="_blank"`）时，屏幕会直接进入视频页，而不是打开一个看不见的新标签页。

相关配置：

```yaml
browser:
  block-popups: true
```

- `true`：改为当前页跳转（推荐）；
- `false`：保留网页原本的新窗口行为，但插件不显示新标签页内容。

跳转后 `/ws info <名称>` 会显示：

```text
网址: https://www.bilibili.com/
当前页面: https://www.bilibili.com/video/BV...
```

`网址` 是屏幕的起始地址/首页；`当前页面` 是浏览器实际所在的页面。`/ws reload` 刷新当前页面，`/ws back` 返回上一页。

删除：

```
/ws remove lobby
```

> 不要手动拆物品展示框；请用 `/ws remove`。展示框被设置为固定、无敌、不可见，正常情况下也拆不掉。

---

## 5. 命令

所有命令都有别名 `/ws`。

| 命令 | 说明 | 权限 |
|---|---|---|
| `/ws about` | 显示版本、作者 XHYLMCX114 / DeepSeek、服务端环境 | `webscreen.use` |
| `/ws create <名称> <网址> [宽] [高]` | 在面前的墙上创建 | `webscreen.admin` |
| `/ws createat <名称> <网址> <世界> <x> <y> <z> <facing> [宽] [高]` | 控制台/定点创建，`facing` 为 SOUTH/NORTH/EAST/WEST（墙面朝向） | `webscreen.admin` |
| `/ws remove <名称>` | 删除屏幕和展示框 | `webscreen.admin` |
| `/ws list` | 列出屏幕 | `webscreen.use` |
| `/ws info <名称>` | 状态、坐标、尺寸、观众数、起始网址、当前页面 | `webscreen.use` |
| `/ws debug <名称>` | 显示半径内玩家与屏幕中心的距离、是否被记录为观众 | `webscreen.admin` |
| `/ws goto <名称> <网址>` | 打开新网址 | `webscreen.admin` |
| `/ws reload <名称>` | 刷新当前页面 | `webscreen.admin` |
| `/ws back\|forward <名称>` | 浏览器历史后退/前进 | `webscreen.admin` |
| `/ws type <名称> <文字...>` | 向当前聚焦的网页元素输入文字 | `webscreen.interact` |
| `/ws key <名称> <按键>` | 发送 Enter/Tab/Backspace/Delete/方向键/PageUp/PageDown/Home/End/Space | `webscreen.interact` |
| `/ws scroll <名称> <up\|down> [格数]` | 滚动网页 | `webscreen.interact` |
| `/ws click <名称> <x> <y> [left\|right]` | 在指定像素坐标点击（调试/脚本） | `webscreen.interact` |
| `/ws stop <名称>` | 停止该屏幕的浏览器 | `webscreen.admin` |
| `/ws start <名称>` | 重新启动该屏幕 | `webscreen.admin` |
| `/ws cleanupmaps` | 清理当前屏幕记录的地图 `.dat` 数据（屏幕继续显示） | `webscreen.admin` |
| `/ws reloadconfig` | 重载配置并重启所有屏幕浏览器 | `webscreen.admin` |

`createat` 的 `<x> <y> <z>` 是**墙块**坐标（不是物品展示框所在空气块），屏幕会从该墙块开始向玩家视角的右方和上方延伸。例如：

```
/ws createat wall https://example.com world 10 64 10 SOUTH 4 3
```

表示墙块 `(10,64,10)` 的南面，空气块在 `z=11`，屏幕占 `x=10..13, y=64..66`。

---

## 6. 配置

`plugins/WebScreen/config.yml`：

```yaml
browser:
  executable: ""                 # 留空自动查找
  headless-mode: new             # new / legacy
  extra-args: []
  startup-timeout-seconds: 30
  page-load-timeout-seconds: 20
  locale: "zh-CN"
  user-agent: ""
  ignore-certificate-errors: false
  proxy: ""                      # 例如 http://127.0.0.1:7890
  no-sandbox: false
  block-popups: true
  debug: false

screens:
  max-screens: 8
  max-width: 8
  max-height: 6
  default-width: 4
  default-height: 3
  render-width: 1280             # 浏览器 CSS 视口宽；0 = 不缩放
  max-render-height: 1600
  fps: 4                         # 1-10
  jpeg-quality: 75
  view-distance: 48
  idle-pause-seconds: 20
  hover-updates: true

security:
  allowed-schemes: [http, https]
  allow-private-addresses: false
```

要点：

- `render-width` 是**浏览器 CSS 视口宽**，不是地图像素宽。网页先在 1280×960 下排版，再压缩到 512×384 的地图像素。像 bilibili 首页这种固定 1100px 宽的桌面页面，如果浏览器只有 512px 宽，只会显示左侧一部分；设为 1280 才能看到完整宽度。
- `render-width: 0` 表示不缩放，浏览器视口等于屏幕像素尺寸（旧行为）。
- 逻辑高度按屏幕比例自动计算，并受 `max-render-height` 限制。
- 如果觉得缩得太小，优先把屏幕做大（例如 6×4），而不是继续提高 `render-width`。
- `fps` 提高会线性增加 CPU、浏览器截图和地图包带宽；建议 2–5。
- `max-width/max-height` 是**格数**，每格 128 像素；8×6=48 张地图，开销很大。
- `view-distance` 内、同一世界的玩家会被计为观众；没有观众一段时间后暂停截图，网页本身不关闭。
- `allow-private-addresses` 为 `true` 时才允许 `localhost`、`127.0.0.1`、`192.168.x.x`、`10.x.x.x` 等地址。局域网网页需要打开它。
- `block-popups` 默认 `true`：把 `window.open` 和 `target="_blank"` 改为当前页跳转，点击 bilibili 视频卡片会直接进入视频页；设为 `false` 会保留网页的新标签页行为，但插件不会显示新标签页内容。
- `browser.extra-args` 可追加 Chromium 参数，例如 `["--proxy-server=http://127.0.0.1:7890"]`。

修改后：

```
/ws reloadconfig
```

会重载配置、关闭旧浏览器、重新绑定现有屏幕（不会删除展示框）。

---

## 7. 安全说明

- 只有 `webscreen.admin`（默认 OP）能创建、删除、导航。
- 默认禁止私网/本机地址，降低 SSRF 风险。
- 但网页自身的 JavaScript 仍可能请求内网、读取浏览器上下文中的数据；这不是完整沙箱。**不要把 OP 给不可信玩家，也不要在屏幕里登录重要账号。**
- 浏览器以服务器进程账户运行；浏览器漏洞等同于服务器风险。保持 Edge/Chrome 更新。
- 浏览器配置目录：`plugins/WebScreen/browser-profile`；日志：`plugins/WebScreen/browser.log`；崩溃后残留进程会在下次启动时按 profile 路径清理。
- 下载被设置为拒绝；JavaScript 弹窗会被自动接受/关闭；页面崩溃/截图连续失败会自动重启页面。

---

## 8. 已知限制

1. **不是完整网页浏览器体验**：没有客户端键盘/鼠标事件，文字通过命令输入，滚动通过命令，鼠标滚轮不可用（原版客户端不上报滚轮）。
2. **分辨率/帧率有限**：每格 128×128，地图调色板约 248 色；小字可能模糊。默认 4 FPS。
3. **没有声音**；视频通常能显示但帧率低。
4. **网页可能识别无头浏览器**，部分站点会拒绝加载、弹验证码或检测自动化。
5. **多玩家共享同一页面**：同一屏幕的浏览器页面是共享的，一个人滚动/点击会影响所有人。
6. **屏幕不能跨区块/跨世界**；墙必须连续，前方必须是空气。
7. **地图在物品展示框中的刷新**依赖插件主动发送地图包；没有观众时会暂停，进入视野后恢复。
8. 服务器重启后浏览器会话（登录 Cookie）不会保留；每次重启重新加载网址。
9. 网页中的 `window.open` 被禁用（可配置），部分 OAuth 登录不可用。

---

## 9. 故障排查

### 屏幕显示“网页加载失败”或一直“正在加载”

1. `/ws info <名称>` 看状态和错误详情。
2. 看 `plugins/WebScreen/browser.log` 和服务器日志中的 `WebScreen` 警告。
3. 确认 Edge/Chrome 存在；在 `config.yml` 写死 `browser.executable`。
4. 确认服务器能访问该网址（代理/防火墙/证书）。
5. `/ws reload <名称>`。
6. 仍失败：停止服务器，删除 `plugins/WebScreen/browser-profile` 再启动（会丢失浏览器缓存/登录态）。

### 浏览器启动日志里只有命令行，没有端口

- Edge/Chrome 的启动器进程会先退出，把工作交给真正的浏览器进程；插件已经按 `--user-data-dir` 识别真正的进程，不会因为启动器退出而误判。
- 如果 30 秒内没有 `DevToolsActivePort`，看 `browser.log`；常见原因是浏览器路径错误、配置文件被占用、权限不足、代理不可用。
- Windows 服务账户没有桌面权限时，无头模式通常仍可运行；若不行，改用有桌面会话的账户启动服务器。

### 地图/展示框不刷新

- 站远一点或走近一点，确认在 `view-distance` 内。
- 确认展示框没有被手动拆掉；`/ws info` 正常时用 `/ws remove` 后重建。
- 降低 `fps` 或屏幕尺寸，观察服务器 TPS。
- 纸张地图更新本身有网络开销；一个 4×3 屏幕每帧约 200 KB 地图数据，4 FPS 约 800 KB/s/观众。

### 只显示网页的一部分（例如 bilibili 只看到左边/右边一块）

原因是浏览器 CSS 视口太窄，而网页本身是固定 1100px/1200px 宽的桌面布局。例如 4×3 屏幕只有 512 个地图像素，如果直接按 512px 宽打开 bilibili，浏览器只会渲染 512px 宽的窗口，右侧内容在窗口外。

修正：

```yaml
screens:
  render-width: 1280
```

然后 `/ws reloadconfig`。插件会先在 1280×960 下渲染网页，再压缩到 512×384，这样能显示完整宽度。`/ws info <名称>` 会显示“浏览器视口”确认。

如果只想恢复旧行为（1 地图像素 = 1 CSS 像素）：

```yaml
screens:
  render-width: 0
```

### 文字输入没反应

- 必须先用左键点击网页中的输入框，让它获得焦点。
- 再执行 `/ws type <名称> 文字`。
- 按 `/ws key <名称> enter` 提交。
- 如果网页使用 iframe 或特殊编辑器，可能需要先点击 iframe 内部。

### 局域网网页打不开

```yaml
security:
  allow-private-addresses: true
```

然后 `/ws reloadconfig`。

---

## 10. 实测记录

在 Windows 10、JDK 21、Paper 1.21.11-132、Edge 157 上验证：

- 插件正常加载，自动找到 Edge；
- 控制台 `createat` 创建 4×3 屏幕，生成 12 个物品展示框、12 张不同地图；
- 浏览器加载 `https://example.com`，`/ws info` 显示“运行中”；
- 原版协议测试客户端收到 12 个 map id 的地图包，12 张图内容哈希各不相同；
- 玩家准星点击屏幕后，网页内注入的 `click` 计数器增加，证明“物品展示框 → 射线 → CDP 鼠标事件”链路可用；
- 玩家执行 `/ws type`、`/ws key`、`/ws scroll`、`/ws click` 均返回成功；
- 服务器重启后屏幕从 `screens.yml` 恢复，展示框按 UUID 重新绑定；
- 玩家执行 `/ws create` 创建 2×2 屏幕成功，`/ws remove` 后展示框被删除；
- 用 `https://www.bilibili.com/` 对比验证：浏览器视口 512×384 时只渲染 1100px 桌面布局的左侧一部分；`render-width: 1280` 后完整渲染 1280×960，再缩放到 512×384，整页宽度可见；点击坐标也按 1280→512 比例换算；
- 在 bilibili 首页点击视频链接（实际为 `target="_blank"`），页面在屏幕内跳转到 `https://www.bilibili.com/video/BV...`，`/ws info` 的“当前页面”同步更新；
- 启动 banner 和 `/ws about` 均显示作者 `XHYLMCX114, DeepSeek`；
- 1.2.0 地图清理验证：加载现有 4×3 屏幕后，`world/data/map_0..11.dat` 被自动删除；新建 2×2 屏幕没有生成任何 `map_*.dat`；删除屏幕、重启服务器后仍无新增地图文件；地图包仍正常发送（测试客户端收到 12 个 map id）。

单元测试：

```
Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
```

---

## 11. 目录

```
src/main/java/io/github/webscreen/
  WebScreenPlugin.java
  browser/        CDP 客户端、无头浏览器进程、页面操作、URL 策略
  command/        /webscreen 命令与 Tab 补全
  config/         配置快照
  render/         地图调色板 LUT、截图切片、状态图
  screen/         屏幕几何、地图/展示框、地图数据清理、浏览器采集、事件监听、持久化
src/main/resources/
  plugin.yml
  config.yml
```

---

## 12. 贡献与许可

欢迎提交 Issue 和 Pull Request。构建与测试：

```bash
mvn clean package
```

本项目使用 [MIT License](LICENSE)。

- 作者：XHYLMCX114, DeepSeek
- 版权：Copyright (c) 2026 XHYLMCX114 and DeepSeek


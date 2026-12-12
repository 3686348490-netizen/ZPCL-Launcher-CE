# ZPCL 插件接口（完整参考）

> 适用版本：**1.5.5 起**，1.5.6 / 1.5.7 有新增（文末有兼容矩阵）。
> 本文按启动器里的实际解析代码整理：`ui/pcl2/data/PclPluginPages.kt`（页面）、
> `ui/pcl2/theme/PclUiTheme.kt`（皮肤）、`game/plugin/ZlPluginManager.kt`（清单与安装）。

启动器**只提供通道，不写业务**：插件给数据和声明，页面怎么画、什么时候弹由启动器决定。
不认识的 `type` 会被整块跳过，不会让启动器崩。

---

## 0. 四类插件

| 类型 | 靠什么识别 | 能做什么 |
|---|---|---|
| 资源包插件 | `plugin.json` 的 `target: "minecraft"` | 往实例目录覆盖 `files/` 里的文件 |
| 界面皮肤插件 | `plugin.json` 的 `ui` 字段 / 带 `ui.json` | 改配色、圆角、玻璃参数、隐藏版块、接管布局 |
| 自带界面插件 | `plugin.json` 的 `entry: true` | 它本身是个 app，启动器只给它入口（首页胶囊 / 插件列表「打开」） |
| 渲染器 / 驱动插件 | APK 的 `meta-data`（不走 `zplugin/`） | 给启动器增加渲染器或 Vulkan 驱动，见第 9 节 |

一个插件可以同时是「皮肤 + 页面」：皮肤管长相，`pages.json` 管插件自己造的新页面。

---

## 1. 插件包结构

```
你的插件.apk
└── assets/zplugin/
    ├── plugin.json     清单（必需）
    ├── ui.json         皮肤参数（皮肤插件才需要）
    ├── pages.json      自定义页面（要在启动器里加页面才需要）
    └── files/          资源包插件要覆盖到实例目录的文件
```

- 启动器只扫描**已安装的应用**（`ZlPluginManager.recognizeInstalled()`），不读外部目录。
- 一个 APK 里有没有 `assets/zplugin/plugin.json`，是唯一的识别标准。
- 卸载插件 = 在启动器里「卸载」或系统里卸载 APK；资源覆盖会按 `applied.json` 逐文件还原。

---

## 2. `plugin.json`

| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `name` | string | `""` | 显示名 |
| `version` | string | `""` | 版本号（仅展示） |
| `author` | string | `""` | 作者（仅展示） |
| `description` | string | `""` | 描述（仅展示） |
| `target` | string | `minecraft` | `minecraft`（覆盖实例文件）/ `launcher`（只做界面） |
| `enabled` | bool | `true` | 安装后是否立即启用 |
| `ui` | string | `""` | 皮肤标识。**非空即视为皮肤插件**，可以不带 `files/` |
| `entry` | bool | `false` | 插件自带界面；启动器给它生成入口 |
| `label` | string | `""` | 入口显示名，不写则用 `name` |

最小清单：

```json
{ "name": "我的插件", "version": "1.0.0", "author": "someone", "target": "launcher", "ui": "my-theme" }
```

> `target: "launcher"` 时不覆盖任何游戏文件，只提供界面/皮肤；写错 `target` 会直接拒绝安装。

---

## 3. 皮肤协议 `ui.json`

字段全部可缺省，缺省用启动器默认值；JSON 写错会退回默认参数，**不会**让界面报错。

### 3.1 顶层

| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `id` | string | 插件 `ui` | 皮肤标识 |
| `name` | string | `""` | 展示名 |
| `renderer` | `glass` / `flat` | `glass` | 画法：玻璃（模糊+折射+高光）/ 纯换色 |
| `rendererClass` | string | — | 插件自己的软玻璃渲染器全限定类名（高级用法，需实现 `PclSkinRenderer`） |
| `rendererScope` | `limited` / `all` | `limited` | 自定义渲染器接管范围：只在低版本接管 / 所有版本 |
| `hidden` | string[] | `[]` | 要隐藏的内置版块，见 3.5 |
| `corner` | number | 内置值 | 卡片圆角（dp） |
| `buttonCorner` | number | 内置值 | 按钮圆角（dp） |
| `palette` | string | — | 调色板标识 |
| `scope` | string | — | 皮肤作用范围（保留字段） |

### 3.2 玻璃参数 `glass`（`renderer = "glass"` 时生效）

| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `blur` | number | `9` | 高斯模糊半径（dp） |
| `refraction` | number | `22` | 边缘折射强度（dp），0 = 只模糊 |
| `refractionHeight` | number | `12` | 折射影响深度（dp） |
| `highlight` | number | `0.62` | 边缘高光强度 0..1 |
| `highlightStyle` | `directional` / `ambient` | `directional` | 方向性镜面边 / 均匀环境柔光；非 `ambient` 即方向性 |
| `highlightAngle` | number | `45` | 高光角度（度），45 = 左上亮 |
| `highlightWidth` | number | `1.2` | 高光边宽（dp），建议 0.8~1.6 |
| `haze` | number | `0` | 光散射雾感 0..1，建议 0.06~0.16 |
| `edgeGlow` | number | `2.5` | 边缘辉光倍数 |
| `shadow` | number | `0.10` | 投影强度 0..1 |
| `vibrancy` | bool | `true` | 背景提饱和 |
| `panel` | bool | `true` | 标题栏/侧栏等大面积是否一起做玻璃 |
| `quality` | `low` / `normal` / `high` | `normal` | 软玻璃底片清晰度（Android 11 及以下、弹窗） |

### 3.3 角色覆盖 `roles`

按角色单独改「要不要玻璃 / 颜色 / 透明度 / 圆角」，不动别的：

```json
"roles": {
  "card":   { "glass": true, "alpha": 0.42, "corner": 12 },
  "button": { "glass": false, "color": "#FF3B7DDD", "corner": 20 },
  "hint":   { "alpha": 0.9 }
}
```

可用角色键（代码里实际使用的全部）：
`card`、`panel`、`sidebar`、`button`、`input`、`check`、`slider`、`pill`、`hint`、`dialog`。

字段：`glass`（bool，`null` = 跟随 `renderer`）、`color`（`#RRGGBB` / `#AARRGGBB`）、`alpha`（0..1）、`corner`（dp）。

### 3.4 布局接管 `layout`

把某个版块的左栏或内容区换成插件声明的页面（页面 id 来自 `pages.json`）：

```json
"layout": {
  "download": { "left": "dl-left", "content": "dl-main" },
  "home":     { "content": "home-main" }
}
```

版块键：`home` / `download` / `link` / `setup` / `other`。只覆盖内容，不动顶栏、侧栏骨架与二级页导航。

### 3.5 隐藏内置项 `hidden`

可用值：`launch`（主页）、`download`、`link`、`setup`、`other`；
设置子页 `setup.launch` / `setup.link` / `setup.ui` / `setup.system` /
`setup.control` / `setup.gamepad` / `setup.java` / `setup.controlManage`；
更多子页 `other.help` / `other.about` / `other.tools` / `other.feedback` / `other.vote`。

### 3.6 其它

| 字段 | 说明 |
|---|---|
| `splash` | 启动画面：`image` / `icon` / `iconSize` / `background` / `accent` / `foreground` / `corner` / `title` / `subtitle` / `durationMs` / `fadeMs` |
| `card` / `sidebar` | `{ "color": "#RRGGBB", "alpha": 0.0~1.0 }` |
| `border` | `{ "mode": "none" / "hairline", "color": "...", "alpha": 0~1 }` |
| `assets` | 素材表，值可以是路径字符串，或 `{ 路径 + 九宫格切片 }` 对象 |
| `slider` | `{ "liquid": true }` 用液态滑条 |
| `button` | `{ "textAlign": "...", "liquid": true }`；`liquid` 默认 false |

---

## 4. 页面协议 `pages.json`

```json
{
  "pages": [
    {
      "id": "dl-main",
      "title": "插件下载页",
      "left": ["列表", "设置"],
      "layout": "scroll",
      "blocks": [ { "type": "title", "text": "你好" } ],
      "footer": [ { "type": "button", "text": "返回", "action": { "type": "back" } } ]
    }
  ],
  "sections": [
    { "section": "download", "left": "dl-left", "content": "dl-main" }
  ],
  "entries": [
    { "section": "download", "label": "插件入口", "page": "dl-main", "position": "top", "display": "page" }
  ]
}
```

### 4.1 `pages[]`

| 字段 | 必填 | 说明 |
|---|---|---|
| `id` | 否 | 页面标识，缺省 `page-<下标>`；`layout` / `entries` / 动作 `page` 都按它找 |
| `title` | **是** | 页面标题；**没有 title 的页面会被丢弃** |
| `left` | 否 | 左栏条目标题列表（有左栏的二级页形态） |
| `layout` | 否 | `scroll`（默认，整页滚动）/ `panel`（内容自己管滚动） |
| `blocks` | 否 | 正文积木，见第 5 节 |
| `footer` | 否 | 底部固定区积木；适合放按钮 |

单页积木总数上限 **400**（含 `footer`），超出的整块忽略，防止把界面撑爆。

### 4.2 `sections[]` —— 整块接管版块

`section` 取 `home` / `download` / `link` / `setup` / `other`；`left`、`content` 各指向一个页面 id，都能省略。

### 4.3 `entries[]` —— 在版块左栏加一条

| 字段 | 说明 |
|---|---|
| `section` | 加到哪个版块（同上） |
| `label` | 条目文字 |
| `page` | 点击后打开的页面 id |
| `position` | `top`（紧跟首个系统条目）/ `end`（默认） |
| `display` | `page`（默认）/ `content`（在内容区展示，不跳二级页） |

---

## 5. 积木（blocks）—— 共 28 种

### 5.1 基础

| `type` | 别名 | 字段 | 说明 |
|---|---|---|---|
| `title` | `heading` | `text` | 一级标题 |
| `subtitle` | `subheading` | `text` | 次级标题（灰色，小一号） |
| `text` | `paragraph` | `text`、`muted` | 正文；`muted: true` 变灰 |
| `card` | — | `title`、`blocks` | 卡片容器，内部可再放积木 |
| `row` | — | `blocks` | 横向并排（内部积木等宽） |
| `divider` | `line` | — | 分割线 |
| `space` | `gap` | `height` | 空白，`height` 0..200（默认 12，dp） |
| `labelled_divider` | `divider_text` | `text` | 中间带文字的分割线 |
| `quote` | `blockquote` | `text` | 引用块（左侧竖线 + 灰字） |
| `code` | `mono` | `text` | 等宽代码块 |

### 5.2 交互

| `type` | 别名 | 字段 | 说明 |
|---|---|---|---|
| `button` | — | `text`、`action`、`primary`、`height` | 按钮；`primary` 高亮，`height` 32..72 |
| `link` | `anchor` | `text`、`action` | 下划线蓝字，点击执行动作 |
| `switch` | `toggle` | `text`、`checked`、`action` | 开关（状态不持久，仅本次停留有效） |
| `checkbox` | `check` | `text`、`checked`、`action` | 勾选项（同上） |
| `input` | `textfield`、`field_input` | `key`、`text`（占位）、`value`、`secret` | 文本输入；`secret: true` 密码样式，`key` 用于 `submit` 收集 |
| `slider` | `range` | `text`、`value`、`action` | 数值滑条；**只显示不回传**，取值请用插件自己的界面 |

### 5.3 数据展示

| `type` | 别名 | 字段 | 说明 |
|---|---|---|---|
| `kv` | `key_value`、`field` | `key`、`text` 或 `value` | 键值行（左灰标签、右正文） |
| `status` | `package_info` | `package`、`text` | 展示某已安装应用的包信息；`text` 为标题 |
| `icon` | — | `resource`、`size` | 图标，`size` 16..128；资源名见 5.5 |
| `image` | `img` | `resource`、`height` | 全宽图片，`height` 24..480；资源名同上 |
| `badge` | `chip`、`tag` | `text` | 小标签 |
| `notice` | `alert`、`tip` | `text`、`level` | 提示条；`level` = `info`（默认）/ `warn` / `error` |
| `progress` | `bar` | `value`、`text` | 进度条；`value` 支持 0..1 或 0..100，`text` 空则显示百分比 |
| `stat` | `metric` | `value`、`text` | 大数字 + 说明（两者都要有） |
| `list` | `bullet_list` | `items`、`ordered` | 列表；`ordered: true` 显示 1./2./3. |
| `table` | `grid_table` | `headers`、`rows` | 表格；`rows` 是二维字符串数组 |
| `steps` | `progress_steps` | `items`、`current` | 步骤条，`current` 及之前高亮 |

### 5.4 数据集合

| `type` | 字段 | 说明 |
|---|---|---|
| `version_collection` | `title`、`method`、`detail_method`、`groups`、`group_icons`、`options` | 版本列表 + 下载源选择，数据由插件 ContentProvider 提供，契约见第 7 节 |

### 5.5 资源名的限制（重要）

`icon`、`image`、`group_icons` 的 `resource` **目前只认四个内置名**：

```
pcl_block_grass
pcl_block_command_block
pcl_block_cobblestone
pcl_block_gold_block
```

其它名字会直接不渲染（不报错、不留空占位）。需要更多图标时告诉我，加一个名字是一行的事。

---

## 6. 动作（actions）—— 共 21 个

动作写在 `action` 字段里（按钮、链接、开关、勾选、滑条、对话框的 `then` 都可用）。

| `type` | 别名 | 字段 | 行为 |
|---|---|---|---|
| `hint` | `toast` | `text`、`level` | 启动器提示条；`level` = `blue`（默认）/ `green` / `red` |
| `page` | — | `id` | 打开同插件内的另一个页面 |
| `section` | — | `value` | 切到内置版块：`home` / `download` / `link` / `setup` / `other` |
| `launch` | — | — | 打开插件自带的界面（需 `entry: true` 且插件 APK 已安装） |
| `install` | — | — | 选一个本地 APK 交给系统安装器 |
| `open` | `url` | `url` | 有 `url` = 开网页；**没有 `url` = 打开插件自己的界面** |
| `copy` | — | `text` | 复制到剪贴板 |
| `app` | `launch_app` | `package` | 启动另一个已安装应用 |
| `app_info` | `settings` | `package` | 打开系统「应用信息」页 |
| `back` | `close` | — | 返回上一页 |
| `submit` | — | `method` | 把本页所有 `input` 打包成 JSON 调插件方法，返回的 `message` 弹提示 |
| `dialog` | `confirm` | `title`、`text`、`danger`、`then` | 原生二次确认，确认后执行 `then` |
| `share` | — | `text` | 系统分享面板 |
| `dial` | `phone` | `number` | 打开拨号盘（不直接拨出） |
| `mail` | `email` | `to`、`subject` | 写邮件 |
| `search` | — | `query`（或 `text`） | 浏览器搜索（必应） |
| `download` | — | `url` | 交给系统 `DownloadManager`，启动器不代下 |
| `store` | `market` | `package` | 打开应用商店详情页 |
| `uninstall` | — | `package` | 卸载应用（走系统确认框） |
| `system_settings` | `sys_settings` | `which`（或 `value`） | `wifi` / `app` / `display` / `storage` / `battery` |
| `call` | `invoke` | `method`、`arg` | 调插件 ContentProvider，返回 `json` 里的 `message` 弹提示 |

> `call` 与 `submit` 只看返回里的 `message`，不会把数据交给页面渲染。要渲染数据请用 `version_collection`。

`dialog` 示例：

```json
{ "type": "button", "text": "清除缓存",
  "action": { "type": "dialog", "title": "确认清除？", "text": "会删掉已下载的文件。",
              "danger": true, "then": { "type": "call", "method": "clearCache" } } }
```

---

## 7. 数据通道（ContentProvider）

插件自己起一个 `ContentProvider`，`authorities` 用 `<包名>.pclplugin`：

```kotlin
// 插件侧
class PluginProvider : ContentProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val json = when (method) {
            "listVersions" -> """{"items":[{"id":"1.21.1","title":"1.21.1","subtitle":"Fabric","group":"正式版","latest":true}]}"""
            else -> """{"message":"已执行 $method"}"""
        }
        return bundleOf("json" to json)
    }
    // query/insert/delete/update 返回 null 即可
}
```

启动器侧调用 `content://<包名>.pclplugin` 的 `call(method, arg)`，约定：

- 成功：`Bundle` 里有 **`json`**（字符串）
- 失败：`Bundle` 里有 **`error`**（错误文案），启动器会原样展示

### 7.1 `version_collection` 的契约

**列表**：`method`（`list_method`）返回

```json
{ "items": [ { "id": "1.21.1", "title": "1.21.1", "subtitle": "Fabric 0.16.9", "group": "正式版", "latest": true } ] }
```

必填 `id`；`title` 缺省用 `id`；`subtitle` 可搜索；`group` 与 `group_icons` 配合决定分组图标；`latest` 打「最新」标记。

**详情 / 下载源**：`detail_method` 收到的 `arg` 是两行文本：

```
<版本 id>
<选中 options 的 value>
```

返回：

```json
{ "items": [ { "title": "GitHub Release", "url": "https://github.com/...", "password": "可空" } ] }
```

- `url` 必须以 `https://` 或 `http://` 开头，否则该条被丢弃
- `password` 只用于展示提取码

**其它字段**：`groups` 限定分组顺序；`group_icons` 是 `分组名 → 资源名` 的表（资源名受 5.5 限制）；`options` 是 `[{ "value": "...", "label": "..." }]`，会渲染成下载源上方的筛选按钮。

---

## 8. 自带界面（`entry: true`）

```json
{ "name": "联机大厅", "entry": true, "label": "联机大厅", "target": "launcher" }
```

启动器在首页生成一枚切换胶囊、在插件列表给它一个「打开」，点击用包名启动插件自己的 Activity。
这类插件不需要 `files/`，也不需要 `ui.json` 和 `pages.json`。

---

## 9. 渲染器 / 驱动插件（走 APK `meta-data`）

### 9.1 渲染器插件

```xml
<meta-data android:name="zalithRendererPlugin" android:value="true" />
<meta-data android:name="renderer" android:value="opengles3:libmygl.so:libmygl.so" />
<meta-data android:name="des" android:value="我的渲染器" />
<meta-data android:name="pojavEnv" android:value="LIBGL_ES=3:DLOPEN=libshim.so" />
<meta-data android:name="minMCVer" android:value="1.20" />
<meta-data android:name="maxMCVer" android:value="26.3" />
```

- `renderer` = `渲染器ID:GL库名:EGL库名`
- `pojavEnv` 用 `:` 分隔多个 `KEY=VALUE`；`DLOPEN=` 里的库会在启动时逐个 dlopen
- 老的 FCL 插件用 `fclPlugin=true` 也能被识别
- 库从插件 APK 的 `nativeLibraryDir` 加载，插件卸载即消失

### 9.2 Vulkan 驱动插件

```xml
<meta-data android:name="fclPlugin" android:value="true" />
<meta-data android:name="driver" android:value="Turnip 24.1" />
```

插件 APK 的 `nativeLibraryDir` 里要有 `libvulkan_freedreno.so`（以及启动器负责 dlopen 的 `liblinkerhook.so`）。

### 9.3 1.5.7 起：从文件导入（不需要做成 APK）

- **渲染器**：版本设置 / 全局渲染设置的下拉里选「从文件导入渲染器」，支持 `.so`、含 `.so` 的 `.zip`、整个目录；
  落在 `files/local_renderers/<名字>/`，同时写 `renderer.json`（`gl` / `egl` / `rendererId` / `env`）。
- **驱动**：下拉里选「从文件导入驱动」，吃 AdrenoTools ZIP（`meta.json` + `libvulkan_freedreno.so`）；
  落在 `files/vulkan_drivers/<名字>/`，启动器会把 `lib/<abi>/*.so` 摊平到根部并补 `liblinkerhook.so`。
- 两者只在 **arm64** 上能真正替换渲染/Vulkan 路径（`ADRENO_POSSIBLE` 只编进 arm64 产物）。

---

## 10. 容错与限制

| 项 | 行为 |
|---|---|
| 未知 `type` | 整块跳过，不报错 |
| `pages.json` / `ui.json` 解析失败 | 页面为空 / 皮肤退回默认参数 |
| 单页积木超过 400 | 超出的忽略 |
| 页面没有 `title` | 该页丢弃 |
| 提示条 | 5 条上限，同文案去重并重新计时；默认 800ms + 字数×180ms |
| `input` / `switch` / `checkbox` 状态 | 只在本次停留期间有效，离开页面即丢 |
| 插件清单缺失/JSON 坏 | 拒绝安装并提示原因 |

## 11. 兼容矩阵

| 启动器版本 | 能力 |
|---|---|
| < 1.5.5 | 基础积木与动作；不认识的 `type` 跳过 |
| 1.5.5 | 皮肤协议（glass / flat）、版块接管、入口条目 |
| 1.5.6 | 积木增至 28 种、动作增至 21 个；`hint` 支持 `green` / `red` |
| 1.5.7 | 渲染器 / 驱动可从文件导入（与插件协议无关，但会影响渲染器下拉的内容） |

## 12. 最小可运行示例

`plugin.json`

```json
{ "name": "示例插件", "version": "1.0.0", "author": "you", "target": "launcher",
  "ui": "demo", "entry": false }
```

`ui.json`

```json
{ "id": "demo", "name": "示例皮肤", "renderer": "glass",
  "corner": 10, "buttonCorner": 18,
  "glass": { "blur": 8, "refraction": 18, "haze": 0.08 },
  "roles": { "card": { "alpha": 0.4 } } }
```

`pages.json`

```json
{
  "pages": [{
    "id": "demo-home", "title": "示例页",
    "blocks": [
      { "type": "title", "text": "示例插件" },
      { "type": "kv", "key": "版本", "value": "1.0.0" },
      { "type": "badge", "text": "已启用" },
      { "type": "steps", "items": ["下载", "校验", "完成"], "current": 1 },
      { "type": "button", "text": "弹个提示", "primary": true,
        "action": { "type": "hint", "text": "点到了", "level": "green" } }
    ]
  }],
  "entries": [{ "section": "download", "label": "示例入口", "page": "demo-home", "position": "top" }]
}
```

装好后：下载版块左栏多出「示例入口」，点进去就是这页；插件列表里能看到它，也可以停用/卸载。

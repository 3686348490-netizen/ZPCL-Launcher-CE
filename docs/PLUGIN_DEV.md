# 插件开发文档（从建工程到发布）

> 三份文档分工：
> - **本文**：怎么把一个插件 APK 做出来、装上、调试、排错。
> - [`PLUGIN_API.md`](PLUGIN_API.md)：字段级参考（积木 / 动作 / 皮肤 / 页面 / 数据通道）。
> - [`PLUGIN_GUIDE.md`](PLUGIN_GUIDE.md)：协议与行为契约的说明。

---

## 1. 环境与硬性要求

| 项 | 要求 | 说明 |
|---|---|---|
| 构建工具 | Android Studio + JDK 17 | AGP 8.x 即可 |
| `minSdk` | 建议 26 | 启动器本身要求 Android 8.0+；插件写 21 也能装，但没必要迁就老系统 |
| `targetSdk` | 34 | 系统要求 |
| 产物 | **APK**（`assembleDebug` / `assembleRelease`） | **不要用 AAB / split-by-abi**：启动器是直接读 APK 里的 `assets/zplugin/`，拆包会读不到 |
| 签名 | 任意签名都行 | 启动器扫描的是「已安装的应用」 |

插件本质就是一个**普通 Android 应用**：装上之后，启动器发现它带 `assets/zplugin/plugin.json`，就把它当插件。

---

## 2. 工程骨架

```
MyPlugin/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/zplugin/        ← 插件协议入口（必须有 plugin.json）
│       │   ├── plugin.json
│       │   ├── ui.json            （皮肤才需要）
│       │   ├── pages.json         （要加页面才需要）
│       │   ├── files/             （资源包插件要覆盖的文件）
│       │   └── res/               （皮肤素材：会被复制到插件目录 res/）
│       └── java/...               （需要数据通道 / 自带界面时才写代码）
└── settings.gradle.kts
```

`app/build.gradle.kts` 关键点：

```kotlin
android {
    namespace = "com.example.myplugin"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.myplugin"   // 包名即插件 id，也是 Provider authorities 前缀
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }
    // 渲染器 / 驱动插件必须打开：库要被解压到 nativeLibraryDir，启动器从那里加载
    packaging { jniLibs { useLegacyPackaging = true } }
}
```

> 只做皮肤/页面时不需要任何依赖，甚至可以不写一行代码（见模板 A）。

---

## 3. 模板 A：纯皮肤插件（零代码，最小）

`AndroidManifest.xml`——不需要 Activity：

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="我的皮肤" />
</manifest>
```

`assets/zplugin/plugin.json`：

```json
{ "name": "我的皮肤", "version": "1.0.0", "author": "you", "target": "launcher", "ui": "my-theme" }
```

`assets/zplugin/ui.json`（最简）：

```json
{ "id": "my-theme", "name": "我的皮肤", "renderer": "glass",
  "corner": 10, "buttonCorner": 18,
  "glass": { "blur": 8, "refraction": 18, "haze": 0.08 } }
```

装好后：**插件列表 → 启用**，界面立即换皮。皮肤素材放 `assets/zplugin/res/`，会原样复制到插件目录 `res/`。

---

## 4. 模板 B：页面 + 数据（ContentProvider）

### 4.1 Manifest

```xml
<application android:label="我的插件">
    <provider
        android:name=".PluginProvider"
        android:authorities="com.example.myplugin.pclplugin"
        android:exported="true" />   <!-- 必须 exported，启动器是另一个应用 -->
</application>
```

authorities 固定格式：**`<你的包名>.pclplugin`**。

### 4.2 Provider（Kotlin，Java 写法等价）

```kotlin
class PluginProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val result = runCatching { handle(method, arg.orEmpty()) }
        return Bundle().apply {
            result.onSuccess { putString("json", it) }
                  .onFailure { putString("error", it.message ?: "插件处理失败") }
        }
    }

    private fun handle(method: String, arg: String): String = when (method) {
        "listVersions" -> """{"items":[
            {"id":"1.21.1","title":"1.21.1","subtitle":"Fabric 0.16.9","group":"正式版","latest":true},
            {"id":"1.20.1","title":"1.20.1","subtitle":"Forge","group":"正式版"}
        ]}"""
        "sources" -> {
            // arg 是两行：版本 id \n 选项值
            val lines = arg.lines()
            val version = lines.getOrNull(0).orEmpty()
            val option = lines.getOrNull(1).orEmpty()
            """{"items":[{"title":"GitHub","url":"https://example.com/$version/$option.jar"}]}"""
        }
        "saveSettings" -> """{"message":"已保存"}"""
        else -> error("未知方法：$method")
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}
```

契约要点：
- 成功 → `Bundle` 放 **`json`**（字符串）；失败 → 放 **`error`**（文案会被原样展示）。
- 同一个方法被调用多次是正常的（列表会被重新拉取），**不要假设只调一次**。
- `call()` 在启动器的后台线程执行，别在里面做长阻塞（>10s 会被当成失败）。

### 4.3 `pages.json`

```json
{
  "pages": [{
    "id": "my-page", "title": "我的页面",
    "blocks": [
      { "type": "text", "text": "下面是版本列表：" },
      { "type": "version_collection",
        "title": "可用版本",
        "method": "listVersions",
        "detail_method": "sources",
        "groups": ["正式版", "快照"],
        "options": [{ "value": "github", "label": "GitHub" }] }
    ]
  }],
  "entries": [{ "section": "download", "label": "我的入口", "page": "my-page", "position": "top" }]
}
```

进入路径：下载版块左栏 → 「我的入口」。

---

## 5. 模板 C：自带界面（`entry: true`）

插件本身就是一个正常应用，启动器只给它入口（首页胶囊 / 插件列表「打开」），点击用
`getLaunchIntentForPackage(包名)` 启动。

```json
{ "name": "联机大厅", "version": "1.0.0", "entry": true, "label": "联机大厅", "target": "launcher" }
```

这种插件不需要 `pages.json` / `ui.json` / `files/`，正常写你的 Activity 即可。

---

## 6. 模板 D：渲染器 / 驱动插件

这类插件**不用** `assets/zplugin/`，靠 APK 的 `<meta-data>` 声明。

### 6.1 渲染器插件

```xml
<application android:label="我的渲染器">
    <meta-data android:name="zalithRendererPlugin" android:value="true" />
    <meta-data android:name="renderer" android:value="opengles3:libmygl.so:libmygl.so" />
    <meta-data android:name="des" android:value="我的渲染器" />
    <meta-data android:name="pojavEnv" android:value="LIBGL_ES=3:DLOPEN=libshim.so" />
    <meta-data android:name="minMCVer" android:value="1.20" />
    <meta-data android:name="maxMCVer" android:value="26.3" />
</application>
```

- `renderer` = `渲染器ID:GL库名:EGL库名`
- `pojavEnv`：`KEY=VALUE` 用 `:` 分隔；`DLOPEN=<库名,...>` 里的库会逐个 dlopen
- 库放 `app/src/main/jniLibs/<abi>/`，**必须 `useLegacyPackaging = true`**：启动器从
  `nativeLibraryDir` 按绝对路径加载，库没解压出来就找不到
- 老式 FCL 插件用 `fclPlugin=true` 同样能被识别

### 6.2 Vulkan 驱动插件

```xml
<meta-data android:name="fclPlugin" android:value="true" />
<meta-data android:name="driver" android:value="Turnip 24.1" />
```

`jniLibs/<abi>/` 里需要 **`libvulkan_freedreno.so`** 和 **`liblinkerhook.so`**（后者可从启动器 APK
的 `lib/<abi>/` 里取；原生层在加载驱动前会在这个目录的命名空间里 dlopen 它）。只在 **arm64** 上生效。

### 6.3 不想做 APK 时

1.5.7 起可以直接在启动器里导入文件：
- 渲染器：`.so` / 含 `.so` 的 zip / 目录 → `files/local_renderers/`
- 驱动：AdrenoTools ZIP（`meta.json` + `libvulkan_freedreno.so`）→ `files/vulkan_drivers/`，启动器自动补 `liblinkerhook.so`

适合自用调试；要分发给别人还是打成 APK 更稳。

---

## 7. 打包、安装、升级

```bash
# 输出 app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

也可以在启动器里 **插件页 → 安装本地 APK** 选择这个文件（走系统安装器）。

- 装完回到启动器：`ZlPluginManager.recognizeInstalled()` 在冷启动时会扫已安装应用，插件自动出现。
- **升级**：改 `versionCode` 后覆盖安装；启动器会重新解包 `assets/`，皮肤素材按文件比对补齐，不用卸载重装。
- 卸载：插件列表里卸载（资源包会按记录还原被覆盖的文件），或系统里卸载 APK。

---

## 8. 调试与排错

### 8.1 看日志

```bash
adb logcat -s ZlPluginManager PclPluginPageHost PclSettings Renderers
```

启动器自身日志：`Android/data/<包名>/files/logs/log_<日期>_<进程>.log`；
游戏日志在同一目录的 `latest_game.log` / `latest_jvm.log`。

### 8.2 先自查 JSON

```bash
python -m json.tool app/src/main/assets/zplugin/plugin.json
python -m json.tool app/src/main/assets/zplugin/pages.json
python -m json.tool app/src/main/assets/zplugin/ui.json
```

启动器对坏 JSON 是**静默降级**（页面为空 / 皮肤退回默认），不会弹错，所以很容易以为是启动器的问题。

### 8.3 常见症状对照表

| 症状 | 最可能的原因 | 处理 |
|---|---|---|
| 插件列表里根本没有它 | 不带 `assets/zplugin/plugin.json`；装成了 split/AAB；APK 没真正安装 | 解包 APK 确认路径是 `assets/zplugin/plugin.json`（不是 `assets/plugin.json`） |
| 皮肤不生效 | `plugin.json` 的 `ui` 为空且没有 `ui.json`；插件未启用 | 补 `ui` 字段；插件列表里启用 |
| 页面打开是空的 | 页面没有 `title`（会被丢弃）；`pages.json` JSON 坏；积木全被跳过 | 每个 page 都要 `title`；先用 `text` 积木验证 |
| 左栏没有入口 | `entries[].section` 不是 `home/download/link/setup/other`；`page` id 对不上 | 小写、逐字对齐 |
| 某个积木不显示 | `type` 拼错 / 字段缺失（如 `stat` 需要 `value` 和 `text`） | 对照 `PLUGIN_API.md` 的字段表 |
| `icon` / `image` 空白 | 资源名不在白名单（目前只有 4 个 `pcl_block_*`） | 换用白名单名，或改用文字/徽标 |
| 版本列表一直转圈 | Provider 没 `exported="true"`；authorities 不是 `<包名>.pclplugin`；`call()` 抛异常 | 用 `adb shell content call --uri content://<包名>.pclplugin --method listVersions` 单测 |
| 列表有数据但下载源为空 | `url` 不是 `http(s)://`；`detail_method` 没按两行参数解析 | 打印 `arg`，确认是「版本 id \n 选项值」 |
| 按钮点了没反应 | `action.type` 拼错；`action` 写在 `blocks` 里而不是 `action` 字段 | 对照动作表；`call` 要写 `method` |
| 提示条一闪就没了 | 这是设计：提示条按字数计时（约 0.8s + 字数×0.18s） | 重要信息用 `notice` 积木常驻，不要用 `hint` |
| `entry` 插件打不开 | `entry: true` 但 APK 没有启动 Activity | 加 LAUNCHER intent-filter |

### 8.4 单独测 Provider

```bash
adb shell content call --uri content://com.example.myplugin.pclplugin --method listVersions
adb shell content call --uri content://com.example.myplugin.pclplugin --method sources --arg $'1.21.1\ngithub'
```

---

## 9. 兼容与发布

| 启动器版本 | 可用能力 |
|---|---|
| 1.5.5 | 皮肤（glass/flat）、版块接管、左栏入口 |
| 1.5.6 | 积木 28 种、动作 21 个，`hint` 支持 green/red |
| 1.5.7 | 渲染器/驱动可从文件导入（与插件协议无关） |

- 老启动器遇到不认识的 `type` 会**整块跳过**，所以新积木可以放心用，只是老版本上看不到。
- 想要「老版本也不难看」：把关键信息放在 `text` / `kv` 这类基础积木里，装饰性的再用新积木。

发布建议：

- 命名 `zpcl-plugin-<名字>-<版本>.apk`，附一份 README 说明适用版本。
- **不要**在 APK 里内置任何私钥（极验 key、对象存储密钥、后台口令）。需要联网就在自己的服务端做。
- 引用第三方资源（OreUI、图标、字体）时保留其许可证，并在 README 注明。
- 插件只能改界面与自己的页面，**不要试图绕过启动器的限制**（比如替启动器实现游戏启动逻辑）——这类插件会被直接判定不合规。

---

## 10. 提交前自查清单

- [ ] `assets/zplugin/plugin.json` 路径正确，JSON 合法
- [ ] `target` 是 `minecraft` 或 `launcher`
- [ ] 皮肤插件有 `ui`（或 `ui.json`），并在插件列表里启用后确认换皮
- [ ] 每个 page 都有 `title`，`blocks` 里没有拼错的 `type`
- [ ] 需要数据的页面：Provider `exported="true"`、authorities 正确、成功返回 `json`、失败返回 `error`
- [ ] `version_collection` 的 `url` 是 http(s)，`detail_method` 按两行参数解析
- [ ] 渲染器/驱动：`useLegacyPackaging = true`，库在 `jniLibs/<abi>/`
- [ ] 升级一次（改 `versionCode` 覆盖安装），确认素材与页面都更新
- [ ] 在真机上看过：浅色/深色、玻璃/纯色两种皮肤下文字都可读

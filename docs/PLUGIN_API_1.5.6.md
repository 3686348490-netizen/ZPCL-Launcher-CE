# 插件接口清单（1.5.6 新增）

> 统计口径：`pages.json` 里插件可用的**积木（block）**与**动作（action）**。
> 本次会话一共新增 **17 种积木 + 12 个动作**，另有 1 处增强（`hint` 支持等级）。
>
> 累计（含原有）：积木 **28** 种、动作 **21** 个。老启动器遇到不认识的 `type` 会**整块跳过**，不会崩。

---

## 一、新增积木（17 种）

| # | `type` | 关键字段 | 渲染效果 |
|---|---|---|---|
| 1 | `notice` | `text`、`level` | 提示条；`level` = `info` / `warn` / `error`（后两者红底红字） |
| 2 | `kv` | `key`、`value` | 键值行：左灰标签、右正文，两端对齐 |
| 3 | `progress` | `value`、`text` | 进度条；`value` 支持 0–1 或 0–100，`text` 空则显示百分比 |
| 4 | `badge` | `text` | 小标签（圆角底色），适合「已启用 3 项」 |
| 5 | `subtitle` | `text` | 次级标题，灰色，比 `title` 小一号 |
| 6 | `quote` | `text` | 引用块：左侧竖线 + 灰字 |
| 7 | `code` | `text` | 等宽代码块，深一档底色 |
| 8 | `list` | `items`、`ordered` | 列表；`ordered: true` 显示 1./2./3.，否则圆点 |
| 9 | `table` | `headers`、`rows` | 表格；`headers` 一行，`rows` 是二维字符串数组 |
| 10 | `stat` | `value`、`text` | 大数字 + 说明，如 `12` + `个实例` |
| 11 | `image` | `resource`、`height` | 全宽图片，资源名规则同 `icon` |
| 12 | `link` | `text`、`action` | 下划线蓝字，点击执行动作 |
| 13 | `checkbox` | `text`、`checked`、`action` | 勾选项，状态仅在本次停留期间有效 |
| 14 | `slider` | `text`、`value`、`action` | 数值滑条，`value` 0–1（**只显示**，取值请用插件自己的界面） |
| 15 | `steps` | `items`、`current` | 步骤条，`current` 及之前的都高亮 |
| 16 | `labelled_divider` | `text` | 中间带文字的分割线 |
| 17 | `input` | `key`、`text`、`value`、`secret` | 文本输入；`secret: true` 按密码显示 |

### 示例

```json
[
  { "type": "subtitle", "text": "运行环境" },
  { "type": "kv", "key": "游戏版本", "value": "1.21.1 · Fabric 0.16.9" },
  { "type": "kv", "key": "分配内存", "value": "4096 MB" },

  { "type": "labelled_divider", "text": "安装进度" },
  { "type": "steps", "items": ["下载", "校验", "解压", "完成"], "current": 2 },
  { "type": "progress", "value": 68, "text": "正在解压运行库（68%）" },

  { "type": "notice", "level": "warn", "text": "卸载整合包会连同存档一起删除，请先备份。" },

  { "type": "stat", "value": "3", "text": "个可用实例" },
  { "type": "badge", "text": "已启用 3 项" },

  { "type": "table",
    "headers": ["名称", "版本", "状态"],
    "rows": [["Fabric API", "0.16.9", "已启用"],
             ["Sodium", "0.6.13", "已禁用"]] },

  { "type": "list", "ordered": true, "items": ["先装 Java 21", "再装游戏", "最后装 Mod"] },

  { "type": "code", "text": "java -jar server.jar nogui" },

  { "type": "checkbox", "text": "下次启动不再提示", "checked": false,
    "action": { "type": "call", "method": "setNoPrompt" } },

  { "type": "link", "text": "查看完整日志",
    "action": { "type": "open", "url": "https://zpcl-docs.craftmc.cn/" } }
]
```

---

## 二、新增动作（12 个）

| # | `type` | 字段 | 行为 |
|---|---|---|---|
| 1 | `back` | — | 返回上一页（插件页自己造了层级时用） |
| 2 | `call` | `method`、`arg` | 调插件 ContentProvider，把返回 `json` 里的 `message` 弹成提示 |
| 3 | `share` | `text` | 系统分享面板 |
| 4 | `dial` | `number` | 打开拨号盘（**不直接拨出**） |
| 5 | `mail` | `to`、`subject` | 写邮件 |
| 6 | `search` | `query` | 浏览器搜索（必应） |
| 7 | `download` | `url` | 交给系统 `DownloadManager`（启动器不代下） |
| 8 | `store` | `package` | 打开应用商店详情页 |
| 9 | `uninstall` | `package` | 卸载应用（走系统确认框） |
| 10 | `system_settings` | `which` | 跳系统设置：`wifi` / `app` / `display` / `storage` / `battery` |
| 11 | `submit` | `method` | 把本页所有 `input` 打成 JSON 调插件方法，返回 `message` 弹提示 |
| 12 | `dialog` | `title`、`text`、`danger`、`then` | 原生二次确认，确认后执行 `then` |

### 增强：`hint` 支持等级

```json
{ "type": "hint", "text": "已保存", "level": "green" }
{ "type": "hint", "text": "保存失败：空间不足", "level": "red" }
```

`level` 取 `blue`（默认）/ `green` / `red`。

---

## 三、边界说明（重要）

启动器**只提供通道，不代做业务**：

- `download` 只是把 URL 交给系统下载器，下载、校验、解压都由插件自己负责；
- `uninstall` / `store` / `system_settings` 都是标准系统 Intent，失败会给提示，但不会静默；
- `slider` 只负责显示，不回传数值 —— 需要用户调参就用插件自己的界面；
- `call` 只把结果里的 `message` 弹出来，不把数据交给页面渲染；要渲染数据请用 `version_collection`。

---

## 四、兼容性

| 启动器版本 | 行为 |
|---|---|
| ≥ 1.5.6 | 全部 16 种积木、10 个动作可用 |
| < 1.5.6 | 不认识的 `type` 整块跳过；`hint` 的 `level` 被忽略（仍弹提示） |

因此新插件可以放心使用这些积木，只是老版本上看不到那几块。

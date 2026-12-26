# 插件系统 API 文档（v1）

> 面向插件开发者与二次开发者。契约版本 `PluginContract.API_VERSION = 1`。
> 配套文档：[插件开发指南](PLUGIN_DEVELOPMENT.zh-CN.md) · [代码结构](CODE_STRUCTURE.zh-CN.md) · [可行性研究](PLUGIN_SYSTEM.zh-CN.md)

---

## 1. 体系概览

```
宿主（质感文件增强版）                     插件（独立 APK，独立进程）
┌──────────────────────────┐            ┌──────────────────────────┐
│ PluginManager.discover() │──PackageManager──▶│ AndroidManifest 声明      │
│ PluginManager.bind()     │◀══ AIDL Binder ══▶│ Service.onBind()         │
│ PluginRouter（打开决策链）│            │   └─ IPluginService.Stub  │
│ PluginChooserDialog      │            │      ├─ open() → 插件 UI   │
│ 设置 → 插件（管理页）      │            │      └─ performAction()    │
└──────────────────────────┘            └──────────────────────────┘
              │ FileProvider content:// URI（每次调用前授权）
              └──────────────────────────────────────────▶
```

三个契约点（插件 Manifest 必须声明）：
1. Service 的 intent-filter action = `me.zhanghai.android.files.action.PLUGIN`
2. Service 的 `android:permission` = `me.zhanghai.android.files.permission.PLUGIN`
3. meta-data：`API_VERSION`（int）与 `NAME`（string）

---

## 2. AIDL 接口

### 2.1 IPluginService（插件实现，宿主调用）

文件：`me/zhanghai/android/files/plugin/api/IPluginService.aidl`

#### `int getApiVersion()`

| 项 | 说明 |
|----|------|
| 能力 | 契约握手。绑定成功后宿主立即调用 |
| 参数 | 无 |
| 返回 | 插件实现的契约版本。必须 `1 ≤ v ≤ 宿主 PluginContract.API_VERSION`，否则宿主禁用插件 |
| 示例 | `override fun getApiVersion(): Int = 1` |

#### `String getCapabilities()`

| 项 | 说明 |
|----|------|
| 能力 | 插件能力自述（JSON 字符串），宿主据此建路由表与管理页 |
| 参数 | 无 |
| 返回 | JSON 字符串，结构见 §3 |
| 示例 | 见 §3.1 |

#### `int open(in Uri uri, String mimeType, in Bundle options)`

| 项 | 说明 |
|----|------|
| 能力 | 打开一个文件的**备用通道**。v1 起宿主优先直接拉起插件的 VIEW Activity（见 §2.3），本方法在 VIEW 解析失败时才被调用 |
| 参数 | `uri`：FileProvider `content://` URI，宿主已授读写权限（**仅本次调用有效，勿持久化**）<br>`mimeType`：文件 MIME（如 `application/pdf`）<br>`options`：可选参数 Bundle（基础类型），键见 §4 |
| 返回 | `0` = 插件已接管；**负值** = 拒绝（宿主回退系统打开）。错误码见 §5 |
| 线程 | Binder 线程（非主线程）；启动 UI 需 `FLAG_ACTIVITY_NEW_TASK` 或自行切主线程 |
| ⚠️ BAL 限制 | Android 14+ 拦截后台组件的 Activity 启动：插件 Service 在无可见界面时 `startActivity` 会被 `BAL_BLOCK`。**推荐声明 VIEW Activity 由宿主代发 Intent**（§2.3），本方法仅作兼容备用 |
| 示例 | 见 §6.2 |

#### `int performAction(String action, in List<Uri> uris, IPluginCallback callback)`

| 项 | 说明 |
|----|------|
| 能力 | 对一组文件执行动作（提取 APK、归类等），异步回传结果 |
| 参数 | `action`：动作名，必须在 capabilities.actions 中声明过<br>`uris`：目标文件 URI 列表（已授权）<br>`callback`：进度/结果/错误回调（跨进程，勿在回调里做耗时操作） |
| 返回 | `0` = 已受理（异步执行）；负值 = 拒绝 |
| 示例 | 见 §6.3 |

#### `String getSettingsActivity()`

| 项 | 说明 |
|----|------|
| 能力 | 插件设置页 Activity 类名 |
| 参数 | 无 |
| 返回 | 类名字符串（如 `com.example.plugin.SettingsActivity`）；空串 = 无设置页。宿主用显式 Intent 打开（要求 Activity `exported="true"`） |

### 2.3 VIEW Activity（推荐的文件打开方式）

宿主在能力校验通过后，**以前台身份**构造并启动以下 Intent（规避 BAL 限制）：

```kotlin
Intent(Intent.ACTION_VIEW)
    .setDataAndType(uri, mimeType)     // content://，宿主已授权
    .setPackage(插件包名)                // 只解析插件内的 Activity
    .putExtra("file_name", 文件名)
    .addFlags(FLAG_GRANT_READ_URI_PERMISSION or FLAG_GRANT_WRITE_URI_PERMISSION)
```

插件需声明导出的 VIEW Activity：

```xml
<activity android:name=".ViewerActivity" android:exported="true">
    <intent-filter>
        <action android:name="android.intent.action.VIEW" />
        <category android:name="android.intent.category.DEFAULT" />
        <data android:mimeType="audio/*" />   <!-- 与 capabilities.mimeTypes 对应 -->
        <data android:scheme="content" />
    </intent-filter>
</activity>
```

Activity 从 `intent.data` 取 URI、`intent.getStringExtra("file_name")` 取显示名。
宿主按「VIEW Activity → IPluginService.open() → 系统 ACTION_VIEW」三级回退。

### 2.2 IPluginCallback（宿主实现，插件回调）

文件：`me/zhanghai/android/files/plugin/api/IPluginCallback.aidl`

| 方法 | 参数 | 说明 |
|------|------|------|
| `void onProgress(int percent, String message)` | percent：0-100；message：阶段描述（可空） | 动作进度。宿主可能显示进度条 |
| `void onResult(String json)` | 结果 JSON（结构由具体动作定义） | 成功结束。回调后本次动作完成 |
| `void onError(int code, String message)` | code：错误码（§5 或插件自定义负值）；message：人类可读描述 | 失败结束 |

**生命周期**：宿主持有回调直到 `onResult`/`onError`。插件进程被杀时 Binder 死亡自动解绑，宿主下次 bind 重建。

---

## 2.4 IPluginHostService（数据面：插件浏览宿主存储空间）

文件：`me/zhanghai/android/files/plugin/api/IPluginHostService.aidl`（契约 v1 补充）。
用途：文件管理器中配置的存储空间（WebDAV / OpenList / SMB…）由宿主承载，
插件经本接口枚举后以 FileProvider content:// URI 读取/播放。

绑定方式：`bindService(Intent(ACTION_PLUGIN_HOST).setPackage("me.zhanghai.android.files"))`，
Service 受 `PERMISSION_PLUGIN_HOST`（normal，插件需 uses-permission）保护，
且宿主会校验调用方确实是已注册插件。

| 方法 | 参数 | 返回 | 说明 |
|------|------|------|------|
| `int getApiVersion()` | — | 版本（当前 1） | 握手 |
| `String listStorages()` | — | JSON 数组：`[{"id","name","type","rootUri"}]` | 列出存储空间；**宿主已对每个 rootUri 做带前缀的读写授权** |
| `String listDirectory(String storageId, String relativePath)` | storageId：清单里的 id；relativePath：`""` 为根、`/` 分隔 | JSON 数组：`[{"name","isDir","size","uri","mimeType"}]`（目录在前） | 逐级浏览；**文件 `uri` 均已按 URI 单独授权**（因 URI 编码形态前缀授权无法覆盖子文件，v1.0.10 起逐条补发），可直接给 ExoPlayer/ContentResolver（防越权：`..` 会被拒绝） |

**使用模式**（宿主自带的音频播放即走此数据面；也可用于其他媒体类插件）：

```kotlin
val storages = JSONArray(host.listStorages())       // 1) 一次授权
val entries = JSONArray(host.listDirectory(id, "Music"))  // 2) 逐级浏览
// 3) 播放：MediaItem.Builder().setUri(Uri.parse(entry.getString("uri")))…
```

## 3. 能力 JSON（getCapabilities 返回值）

### 3.1 结构

```json
{
  "name": "PDF 阅读器",
  "version": "1.0.0",
  "capabilities": ["viewer"],
  "mimeTypes": ["application/pdf"],
  "actions": [
    {
      "name": "extract_apk",
      "label": "提取 APK",
      "mimeTypes": ["application/vnd.android.package-archive"]
    }
  ],
  "priority": 100,
  "settingsActivity": "com.example.plugin.SettingsActivity"
}
```

### 3.2 字段说明

| 键 | 类型 | 必填 | 说明 |
|----|------|------|------|
| `name` | string | 是 | 显示名（可中文），管理页/选择器优先用它（高于清单 label） |
| `version` | string | 建议 | 插件自身版本号，展示用 |
| `capabilities` | string[] | 是 | 能力类型：`viewer`（文件查看器）/ `action`（文件动作）/ `page`（整页 UI）。至少一个 |
| `mimeTypes` | string[] | viewer 必填 | 可处理的 MIME。支持精确（`application/pdf`）与前缀通配（`text/*`）。**空数组 = 不匹配任何文件** |
| `actions` | object[] | action 必填 | 声明的文件动作列表（结构见下） |
| `priority` | int | 否 | 路由优先级，大者优先。默认 0 |
| `settingsActivity` | string | 否 | 设置页 Activity 全类名；空/缺省 = 无设置页 |

动作对象：

| 键 | 类型 | 说明 |
|----|------|------|
| `name` | string | 动作标识（performAction 的 action 参数） |
| `label` | string | 显示名（动作菜单项文字） |
| `mimeTypes` | string[] | 适用 MIME；空 = 全部文件 |

### 3.3 解析容错

宿主用 `optXxx` 容错解析：坏 JSON → 空能力（插件在路由中不生效但不崩宿主）；未知键忽略（向前兼容）。

---

## 4. open() options Bundle 键

均为基础类型（保证跨进程稳定）：

| 键 | 类型 | 常量 | 说明 |
|----|------|------|------|
| `storage_id` | Long | `OPT_STORAGE_ID` | 宿主侧存储 id（展示来源用，勿用于鉴权） |
| `file_name` | String | `OPT_FILE_NAME` | 文件名（显示用，宿主保证已填） |
| `file_size` | Long | `OPT_FILE_SIZE` | 文件大小（字节） |

未来版本新增键不会破坏旧插件（Bundle 忽略未知键）。

---

## 5. 错误码（PluginContract 常量）

| 常量 | 值 | 语义 |
|------|----|------|
| `ERR_UNKNOWN` | -1 | 未知错误 |
| `ERR_ACTION_UNSUPPORTED` | -2 | 动作名未声明 |
| `ERR_BAD_URI` | -3 | URI 无效或无法打开 |
| `ERR_VERSION` | -4 | 契约版本不兼容 |

插件可在 `onError` 中传自定义负值（≤ -100 建议，避免与保留码冲突）。

---

## 6. 宿主侧行为约定（路由决策链）

打开文件时（`PluginRouter.decide`）：

```
1. 内置查看器能处理（本应用 Activity 声明了该 MIME 的 ACTION_VIEW）？→ 原逻辑（不打扰）
2. 无内置，且发现插件：
   ├─ 单插件 → 直接绑定并 open()（失败自动回退系统）
   └─ 多插件 → 弹「选择插件打开」对话框（插件名 + 其他应用）
3. 无插件 → 原 ACTION_VIEW 系统分发
```

「打开方式」显式流程（长按 → 打开方式）：若存在任何插件，先弹「选择插件打开」（含"其他应用"回退到系统 chooser，可选编辑/打开为）。

**注意**：因内置优先，若某 MIME 有内置查看器（如 text/plain 有内置文本查看器），
viewer 插件不会在"直接点开"时触发；请引导用户经「打开方式」选用，或发布无内置
覆盖的 MIME（如 `application/pdf`）。

---

## 7. 完整示例

### 7.1 Manifest（三要素）

```xml
<service
    android:name=".SamplePluginService"
    android:exported="true"
    android:permission="me.zhanghai.android.files.permission.PLUGIN">
    <intent-filter>
        <action android:name="me.zhanghai.android.files.action.PLUGIN" />
    </intent-filter>
    <meta-data
        android:name="me.zhanghai.android.files.plugin.API_VERSION"
        android:value="1" />
    <meta-data
        android:name="me.zhanghai.android.files.plugin.NAME"
        android:value="@string/app_name" />
</service>
```

### 7.2 Service + open()

```kotlin
class SamplePluginService : Service() {
    private val binder = object : IPluginService.Stub() {
        override fun getApiVersion(): Int = 1

        override fun getCapabilities(): String = """
            {"name":"示例文本查看器","version":"1.0.0",
             "capabilities":["viewer"],
             "mimeTypes":["text/plain","text/*"],
             "actions":[],"priority":100,"settingsActivity":""}
        """.trimIndent()

        override fun open(uri: Uri?, mimeType: String?, options: Bundle?): Int {
            if (uri == null) return -3
            val intent = Intent(this@SamplePluginService, ViewerActivity::class.java).apply {
                data = uri
                putExtra("file_name", options?.getString("file_name") ?: "")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            return 0   // 已接管
        }

        override fun performAction(action: String?, uris: MutableList<Uri>?,
                                   callback: IPluginCallback?): Int {
            callback?.onError(-2, "unsupported: $action")
            return -2
        }

        override fun getSettingsActivity(): String = ""
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
```

### 7.3 performAction（异步动作）

```kotlin
override fun performAction(action: String?, uris: MutableList<Uri>?,
                           callback: IPluginCallback?): Int {
    if (action != "extract_apk" || uris == null) return -2
    thread {
        try {
            for ((i, uri) in uris.withIndex()) {
                callback?.onProgress(i * 100 / uris.size, "正在提取 ${uri.lastPathSegment}")
                // … 读写文件（URI 已授权）…
            }
            callback?.onResult("""{"exported":${uris.size}}""")
        } catch (e: Exception) {
            callback?.onError(-1, e.message ?: "failed")
        }
    }
    return 0   // 已受理
}
```

### 7.4 读取文件内容（Activity 内）

```kotlin
contentResolver.openInputStream(intent.data!!)?.use { input ->
    val bytes = input.readBytes()   // content:// URI 已获授权
}
```

---

## 8. 版本与兼容

| 变更类型 | 规则 |
|----------|------|
| 新增可选字段/Bundle 键 | 不升版本（旧插件忽略未知键） |
| 新增接口方法 | 升版本；宿主保留旧接口 ≥ 2 个版本周期 |
| 修改方法签名/语义 | 升版本，旧版本插件被禁用并提示 |

宿主接受范围：`1 ≤ 插件 apiVersion ≤ 宿主 API_VERSION`。

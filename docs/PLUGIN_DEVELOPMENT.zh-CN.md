# 插件开发指南

> 从零开发一个质感文件增强版插件。接口细节见 [PLUGIN_API](PLUGIN_API.zh-CN.md)。
> 可运行的参考实现在仓库 `plugin-sample/`（示例文本查看器，约 150 行）。

---

## 1. 快速开始

### 1.1 创建工程

新建 Android 应用工程（建议 minSdk 23，与宿主一致），不需要任何依赖库——
契约通过 AIDL 自带：

```
app/src/main/
├── aidl/me/zhanghai/android/files/plugin/api/
│   ├── IPluginService.aidl        ← 从宿主仓库复制（一字不改）
│   └── IPluginCallback.aidl       ← 从宿主仓库复制
├── java/com/example/myplugin/
│   ├── MyPluginService.kt         ← Service + Stub 实现
│   └── ViewerActivity.kt          ← 插件 UI
└── AndroidManifest.xml            ← 三要素声明
```

**AIDL 文件必须保持包路径 `me/zhanghai/android/files/plugin/api/`**（生成类的
包名由目录结构决定，与宿主的 Stub/Proxy 匹配）。

### 1.2 build.gradle 要点

```gradle
apply plugin: 'com.android.application'

android {
    namespace 'com.example.myplugin'
    compileSdk 36
    defaultConfig { minSdk 23; targetSdk 36 }

    buildFeatures {
        aidl true    // AGP 9 必须显式开启，否则 AIDL 不编译
    }
}
```

> AGP 9（含内置 Kotlin）不要加 `kotlin-android` 插件；`kotlinOptions` 块也不再
> 受支持，用 `compileOptions` 即可。

### 1.3 Manifest 三要素

```xml
<service
    android:name=".MyPluginService"
    android:exported="true"
    android:permission="me.zhanghai.android.files.permission.PLUGIN">
    <intent-filter>
        <action android:name="me.zhanghai.android.files.action.PLUGIN" />
    </intent-filter>
    <meta-data android:name="me.zhanghai.android.files.plugin.API_VERSION"
        android:value="1" />
    <meta-data android:name="me.zhanghai.android.files.plugin.NAME"
        android:value="@string/app_name" />
</service>
```

缺一不可：缺 action → 宿主发现不了；缺 permission → 宿主跳过（契约校验）；
缺 meta-data → 版本校验失败被拒。

### 1.4 实现 Service

**关键区分**（最常见错误）：
- Manifest 的 `<service>` 类必须继承 **`android.app.Service`**
- `IPluginService.Stub` 是 **Binder 骨架**，由 `onBind()` 返回
- ❌ `class MyPluginService : IPluginService.Stub()` → 运行时
  `ClassCastException: cannot be cast to android.app.Service`

```kotlin
class MyPluginService : Service() {
    private val binder = object : IPluginService.Stub() {
        override fun getApiVersion() = 1
        override fun getCapabilities() = """{"name":"…","capabilities":["viewer"],
            "mimeTypes":["application/pdf"],"actions":[],"priority":0}"""
        override fun open(uri: Uri?, mimeType: String?, options: Bundle?): Int { … return 0 }
        override fun performAction(action: String?, uris: MutableList<Uri>?,
                                   callback: IPluginCallback?) = -2
        override fun getSettingsActivity() = ""
    }
    override fun onBind(intent: Intent?): IBinder = binder
}
```

### 1.5 装机验证

1. 先安装宿主（质感文件增强版），再安装插件 APK（顺序不限）
2. 宿主 → 设置 → 插件：应列出你的插件
3. 打开一个你的 MIME 覆盖的文件（无内置查看器的类型直接点开；有内置的走
   长按 → 打开方式）

---

## 2. 五类典型插件怎么做

| 插件 | capabilities | 关键实现点 |
|------|--------------|-----------|
| **媒体播放器** | viewer，`audio/*`、`video/*` | ExoPlayer/MediaPlayer + 前台 Service 通知栏；URI 只在本次有效，长播放建议立刻把流缓存到插件私有目录 |
| **PDF 阅读器** | viewer，`application/pdf` | `PdfRenderer`（API 21+）或第三方库；大文件注意分页渲染内存 |
| **代码编辑器** | viewer，`text/*` | ⚠️ text/plain 有内置文本查看器——直接点开不会触发你的插件，用户走「打开方式」。保存回写用 `contentResolver.openOutputStream(uri)` |
| **文件分类管理器** | page + action | 需向宿主申请目录查询扩展（当前 API v1 未开放，见 §5 路线）；标签数据存插件私有库 |
| **APK 提取** | action，`application/vnd.android.package-archive` | `performAction("extract_apk", …)` 逐个复制 URI 内容到目标目录；`onProgress` 汇报进度 |

---

## 3. 实现要点与陷阱

### 3.1 URI 权限

- 宿主在调用 `open()`/`performAction()` **之前**对每个 URI 做了
  `grantUriPermission(插件包, uri, READ|WRITE)`
- 授权是**单 URI、临时**的——`takePersistableUriPermission` 对授权 URI 无效，
  不要存 URI 到磁盘；需要后台继续访问时先复制内容到插件私有目录
- 读写文件一律 `contentResolver.openInputStream/openOutputStream(uri)`

### 3.2 线程与进程

- `open()` / `performAction()` 在 **Binder 线程**执行，禁止在里面做 UI；
  启动 Activity 记得 `FLAG_ACTIVITY_NEW_TASK`（Service 上下文要求）
- 耗时操作放自有线程/协程，结果经 `IPluginCallback` 回传
- 插件崩溃不影响宿主（独立进程）；宿主绑定死亡自动重连

### 3.3 Kotlin 注释坑（实测）

**Kotlin 块注释可嵌套**——注释里写 `text/*` 会被解析成开启嵌套注释，导致
"Unclosed comment" 奇怪编译错误。通配写法用 `text/＋`、`text/X` 等替代；
字符串字面量里的 `"text/*"` 无此问题。

### 3.4 MIME 匹配

宿主按 §API 的 `matchesMime` 匹配：精确或前缀通配（`text/*`）。
`getCapabilities()` 里**不声明**的 MIME 不会路由给你（open() 也不会被调用）。

### 3.5 Activity 启动与 BAL 限制（实测）

文件打开的**推荐实现是声明 VIEW Activity**（见 API 文档 §2.3），由宿主（前台）
代发 Intent——插件 Service 内部 `startActivity` 在 Android 14+ 会被后台活动
启动（BAL）限制拦截（实测 `BAL_BLOCK`，界面无任何反应）。`IPluginService.open()`
保留为兼容备用通道。

### 3.6 与内置查看器的关系

路由优先级：**内置 > 插件 > 系统**。有内置查看器的 MIME（图片、文本），
插件只在「打开方式」中出现。要让插件成为默认：发布无内置覆盖的 MIME，
或在文档中引导用户使用「打开方式」。

---

## 4. 调试技巧

| 症状 | 排查 |
|------|------|
| 设置→插件列表里没有你的插件 | 三要素是否齐全（action/permission/meta-data）；`adb shell dumpsys package com.example.myplugin \| grep -A5 PLUGIN` |
| 列表有，点开没反应 | logcat 过滤 `PluginManager`；检查 getApiVersion 返回值与 capabilities JSON 是否合法 |
| `ClassCastException: cannot be cast to android.app.Service` | Service 没继承 `android.app.Service`（见 §1.4） |
| "该插件没有设置页" | `settingsActivity` 为空或 Activity 未 `exported="true"` |
| 文件内容读不出 | URI 授权是否生效（宿主 open 前已 grant）；是否误用了文件路径而非 content:// |

---

## 5. API 演进路线（宿主侧）

| 计划 | 内容 |
|------|------|
| v2（计划） | 目录查询 API（分类管理器需要）；打开默认值记忆；插件动作挂到多选菜单 |
| 长期 | 插件贡献导航抽屉入口；标签存储 ContentProvider；插件间协作 |

当前 v1 已足够支撑：媒体播放器、PDF 阅读器、代码编辑器（经打开方式）、
APK 提取（action 通道已就绪，宿主菜单挂载在 v2 开放）。

---

## 6. 检查清单（发布前）

- [ ] AIDL 两文件与宿主仓库一致（复制而非重写）
- [ ] Manifest 三要素齐全，Activity 均明确 `exported`
- [ ] `getApiVersion()` 与 meta-data 版本一致
- [ ] capabilities JSON 可被 `org.json.JSONObject` 解析
- [ ] open() 返回 0 / 负值语义正确；拒绝时返回负值让宿主回退
- [ ] 不持久化 content:// URI；后台访问先复制内容
- [ ] 在「设置 → 插件」可见、点开有反馈、卸载后宿主列表消失

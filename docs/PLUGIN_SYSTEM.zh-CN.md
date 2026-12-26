# 质感文件增强版 · 插件系统可行性研究

> **状态（v1.1.0+）**：音频播放已作为本体能力内置（Media3 播放服务 + 同目录队列 +
> 后台/通知控制），点击音频文件默认直接在本应用内播放。插件系统继续服务
> PDF 阅读器、代码编辑器等其他扩展类型；外部媒体类插件仍可通过「打开方式」
> 显式调用（覆盖内置）。
>
> 目标：让应用可通过插件扩展出**媒体播放器、PDF 阅读器、代码编辑器、文件分类管理器、APK 提取**等能力。
> 本文给出：现状盘点 → 三种候选方案对比 → 推荐架构（接口/API 设计）→ 五类插件的落地映射 →
> 潜在 bug 与风险清单 → 需要改造的代码点 → 分阶段实施建议。

---

## 1. 现状盘点：代码里已经存在的"准扩展点"

| 扩展点 | 现状 | 对插件系统的意义 |
|--------|------|------------------|
| **文件打开路由**（`FileListFragment` ~L1246-1284） | `fileProviderUri.createViewIntent(mimeType)` 发 `ACTION_VIEW`，系统分发或内置 viewer 处理 | **天然插件缝**：任何外部应用声明对应 MIME 的 Intent-Filter 即可被选中；插件系统只需增强"优先内置/插件"的决策层 |
| **内置 viewer**（`viewer/image`、`viewer/text`） | 硬编码两三种类型 | 新 viewer（PDF/音视频/代码）不应再塞进宿主——正是插件的用武之地 |
| **FileProvider**（`file/FileProvider.kt`） | 把 NIO2 Path 暴露为 `content://` URI，支持 openFile/流式读写 | 插件获取文件内容的**标准通道**（URI 授权，无需直接碰文件系统） |
| **文件动作菜单**（`fileaction/` + `FileListFragment` 多选动作） | 固定动作集（复制/删除/压缩…） | 插件贡献动作（"用 XX 打开""提取 APK""归类"）的挂载点 |
| **导航抽屉**（`navigation/NavigationItems.kt`） | 静态条目列表 | 插件可注册入口（如"我的播放列表""分类视图"） |
| **provider/remote/** | 跨进程 Binder 的文件系统通道 | 重计算插件（如媒体扫描）跑独立进程时复用该模式 |
| **Applications 目录**（应用列表） | 已能列出已装应用 | APK 提取插件可直接基于此扩展 |

**结论先行**：现有架构（Path 抽象 + FileProvider + Intent 路由）对插件化非常友好——
文件访问层无需重造，插件系统的工作量集中在 **发现/注册/通信/沙箱** 四件事上。

---

## 2. 三种候选方案对比

| 维度 | A. Intent 轻集成 | B. 进程外插件（AIDL 服务）★推荐 | C. 进程内动态加载（DexClassLoader） |
|------|------------------|-------------------------------|----------------------------------|
| 形态 | 插件是普通 App，声明 Intent-Filter | 插件是 APK（安装或单文件），实现约定 AIDL Service | 插件是 dex/apk 文件，宿主加载进自己进程 |
| 文件访问 | FileProvider URI 授权 | 同左（IPC 后仍用 URI/流） | 可直接拿 Path，权限最深 |
| UI 集成 | 只能整页跳转 | Activity 跳转 + 可回传结果；受控 Fragment 需额外约定 | 可嵌入任意 View（最灵活） |
| 稳定性 | 插件崩溃不影响宿主 | **进程隔离**，崩溃不影响宿主 | **一崩全崩**；类冲突/资源冲突高发 |
| 实现成本 | 低（几乎零改造） | 中（契约库 + 管理器） | 高（热修级复杂度 + 安全审计） |
| 安全性 | 系统级隔离 | 进程隔离 + 权限白名单 | 加载任意代码 = 任意代码执行 |
| 升级兼容 | 各自升级 | 契约版本协商 | 宿主强耦合，升级易碎 |
| 典型先例 | 系统"打开方式" | Xposed 模块管理器、输入法框架 | Tachiyomi 插件、各种"加载外部 dex" |

**推荐：B（AIDL 进程外插件）为主体，A（Intent 路由）作为兜底/最简插件形态。**
理由：本应用是文件管理器，稳定性是生命线；进程内加载 dex 一旦插件质量参差会毁掉口碑。
B 方案以 IPC 契约换隔离，功能上足够支撑全部五类目标插件（见 §4）。

---

## 3. 推荐架构设计

### 3.1 总体拓扑

```
┌──────────── 宿主 App（本应用）────────────┐
│  PluginManager（发现/绑定/生命周期）        │
│  PluginRegistry（能力注册表：MIME/动作/入口）│
│  OpenRouter（打开决策：内置 > 插件 > 系统） │
│  插件入口 Activity（列表/设置/详情壳）      │
├──────────── 契约层（plugin-api AAR）───────┤
│  IPluginService.aidl（查询能力/打开文件）   │
│  IPluginCallback.aidl（进度/结果回传）     │
│  PluginManifest 常量（meta-data 键）        │
│  版本号 PLUGIN_API_VERSION                 │
├──────────── 插件 APK（独立进程）────────────┤
│  声明：权限 + meta-data（能力/MIME/动作）    │
│  Service 实现 IPluginService               │
│  UI：Activity（播放器/阅读器/编辑器界面）    │
└──────────────────────────────────────────┘
```

### 3.2 插件的"身份证"：Manifest 约定

```xml
<!-- 插件 APK 的 AndroidManifest.xml -->
<manifest package="com.example.mfplugin.pdfviewer">
    <!-- 插件身份声明（宿主以此发现，免误装普通应用） -->
    <uses-permission android:name="me.zhanghai.android.files.permission.PLUGIN" />
    <permission android:name="com.example.mfplugin.pdfviewer.PERMISSION"
        android:protectionLevel="signature" />

    <application>
        <service android:name=".PluginService"
            android:exported="true"
            android:permission="me.zhanghai.android.files.permission.PLUGIN">
            <!-- 能力声明：宿主 PackageManager 读 meta-data 建注册表 -->
            <meta-data android:name="mf.plugin.api" android:value="1" />
            <meta-data android:name="mf.plugin.name" android:value="PDF 阅读器" />
            <meta-data android:name="mf.plugin.capabilities" android:value="viewer" />
            <meta-data android:name="mf.plugin.mime" android:value="application/pdf" />
            <!-- 可选：贡献的文件动作 -->
            <meta-data android:name="mf.plugin.actions" android:value="extract_apk,classify" />
        </service>
    </application>
</manifest>
```

宿主侧 `<queries>` 需声明该 permission（Android 11+ 包可见性）：
```xml
<queries>
    <intent><action android:name="me.zhanghai.android.files.action.PLUGIN" /></intent>
</queries>
```

### 3.3 核心 API（plugin-api 契约库）

```java
// IPluginService.aidl —— 插件实现、宿主调用
interface IPluginService {
    /** 契约握手：返回插件实现的 API 版本（宿主校验兼容区间）。 */
    int getApiVersion();

    /** 能力查询：viewer / action / page / extractor 的结构化描述（JSON）。 */
    String getCapabilities();

    /**
     * 打开一个文件。uri 为 FileProvider content:// URI（宿主已授权）。
     * 返回值：0=插件已接管（自行启动 UI）；<0=拒绝（宿主走兜底路由）。
     */
    int open(in Uri uri, String mimeType, in Bundle options);

    /** 执行文件动作（extract_apk/classify/...），异步结果经 IPluginCallback 回传。 */
    int performAction(String action, in List<Uri> uris, IPluginCallback callback);

    /** 插件自述的设置页 Activity 类名（宿主用显式 Intent 打开，免加载插件代码）。 */
    String getSettingsActivity();
}

// IPluginCallback.aidl —— 宿主实现、插件回调
interface IPluginCallback {
    void onProgress(int percent, String message);
    void onResult(String json);
    void onError(int code, String message);
}
```

宿主侧管理器（伪代码骨架）：

```kotlin
object PluginManager {
    /** 发现：扫声明了 PLUGIN permission 的 Service，读 meta-data 建注册表 */
    fun discover(): List<PluginDescriptor>
    /** 绑定：按需 bindService（连接池、死亡代理自动重连） */
    suspend fun bind(id: String): IPluginService?
    /** 打开决策链：内置 viewer → 已注册插件（按 MIME 优先级）→ 系统 ACTION_VIEW */
    fun routeOpen(path: Path, mimeType: MimeType): OpenDecision
}
```

### 3.4 打开决策链（OpenRouter）

```
用户点击文件
  → mimeType 分类
  → 内置能力覆盖？（图片/文本/压缩包 → 走现状逻辑，不回归）
  → PluginRegistry 查 mimeType 的插件（多个 → "打开方式"选择器，记住默认）
  → 无插件 → ACTION_VIEW 系统分发（现状兜底）
```

---

## 4. 五类目标插件的落地映射

| 插件 | 能力类型 | 宿主提供的数据 | 需要的 API | 难点 |
|------|---------|---------------|-----------|------|
| **媒体播放器** | viewer | FileProvider URI（音频/视频 MIME）+ 播放列表（目录 Path 列表） | `open(uri, mime)` + 后台服务通知栏控制 | 长音频/视频的持续 URI 授权（`takePersistableUriPermission`）；MediaSession 与宿主通知共存 |
| **PDF 阅读器** | viewer | FileProvider URI（application/pdf） | `open(uri, mime)`；可选目录书签 | 大 PDF 渲染内存；进度同步（页码回传宿主记住） |
| **代码编辑器** | viewer + action | 文本流（FileProvider openFile）+ 保存回写 | `open(uri, "text/*")` + 保存流 | 编码/大文件；保存冲突（宿主改了同一文件）需 mtime 校验 |
| **文件分类管理器** | page + action | 目录列表查询（复用 provider/remote 查询接口）+ 打标签的元数据存储 | 新增 `queryDirectory(uri)` + 标签存储（插件私有库或宿主 ContentProvider） | 分类元数据与文件生命周期同步（删除文件后孤儿标签） |
| **APK 提取** | extractor/action | 已装应用列表（`Applications` 机制）+ APK 路径 + 导出目录 URI | `performAction("extract_apk", uris)` + 应用列表查询 API（宿主新增导出接口） | 系统应用多 APK/split 提取完整性；导出到用户目录的写权限 |

**关键判断**：五类插件里只有"文件分类管理器"需要宿主**新增数据面 API**
（目录查询/标签存储）；其余四类靠现有 FileProvider + Intent 机制就能撑起来。
所以最小可行插件系统 = **契约库 + PluginManager + OpenRouter**，数据面 API 可二期加。

---

## 5. 潜在 bug 与风险清单

| # | 风险 | 触发场景 | 缓解措施 |
|---|------|---------|---------|
| 1 | **URI 授权失效** | 插件进程重启后缓存的 content:// 失效；ACTION_VIEW 临时授权只覆盖一次调用 | 宿主在 `open()` 前重新 `grantUriPermission`；文档要求插件即时消费不落库 URI |
| 2 | **插件崩溃牵连体验** | 恶意/劣质插件 Service ANR | 独立进程（`android:process=":plugin"`）+ bind 超时 + 死亡代理（DeathRecipient）自动解绑并提示 |
| 3 | **类/资源冲突** | 若未来走进程内加载：插件带同名 so/类 | 本方案进程外天然规避；so 层面提醒插件自带 so 不得与宿主同名 |
| 4 | **契约版本漂移** | 插件编译于 API v1，宿主升到 v3 收紧了字段 | `getApiVersion()` 握手 + 宿主保留 v1 兼容分支至少 2 个版本周期 |
| 5 | **包可见性（Android 11+）** | 未声明 `<queries>` 导致 discover() 扫不到插件 | 宿主 manifest 固定声明 intent query；文档写死 action 字符串 |
| 6 | **权限提升** | 恶意插件冒充系统动作读遍用户文件 | 契约层只发"按需 URI"（单文件授权）；action 白名单（宿主只转发注册过的动作名） |
| 7 | **R8 混淆破坏反射** | 宿主用反射读插件 meta-data 的自定义 Class | meta-data 只存字符串/原始类型；契约 AIDL 接口在 proguard 中 keep（已在 proguard-rules 模式里） |
| 8 | **Parcel/Bundle 版本** | Bundle options 跨进程字段演进 | options 只用基础类型；未知键忽略 |
| 9 | **宿主多进程** | provider/remote 的文件进程与插件绑定进程不一致 | PluginManager 约定只在主进程绑定（`Application` 初始化时进程名判断） |
| 10 | **WebView 类插件被禁 JS** | 若插件是 WebView 壳 | 宿主不承载插件 WebView（插件自己起 Activity），规避 |

---

## 6. 需要改造的代码点（宿主侧）

| 改造 | 位置 | 内容 | 规模 |
|------|------|------|------|
| ① 契约库 | 新建 `plugin-api/`（Android Library 模块） | IPluginService/IPluginCallback AIDL + 常量 + Descriptor 模型 | 小 |
| ② PluginManager | 新建 `app/.../plugin/` 包 | discover/bind/路由/生命周期 | 中 |
| ③ OpenRouter 挂钩 | `FileListFragment` L1246-1284（openFile 逻辑） | 决策链插入"插件优先"分支 | 小 |
| ④ 打开方式选择器 | 新建轻量 Dialog（或复用系统 chooser） | 多插件冲突时选择 + 记住默认 | 小 |
| ⑤ 动作菜单挂钩 | `fileaction/` 与多选动作列表 | 动态追加插件动作项 | 小 |
| ⑥ 导航入口 | `navigation/NavigationItems.kt` | 插件页面入口注册 | 小 |
| ⑦ 应用列表导出 API | `Applications` 机制附近 | APK 提取插件需要的应用元数据查询 | 中 |
| ⑧ 设置页 | `settings/` | 插件管理页（启用/禁用/卸载跳转/版本） | 小 |
| ⑨ manifest | `AndroidManifest.xml` | `<queries>` + PLUGIN permission 定义 | 极小 |

**不需要动**：provider 层（文件系统抽象）、OpenList 集成层、存储配置层——
插件只消费 FileProvider URI 与 Path 列表，不侵入这两层。

---

## 7. 分阶段实施建议

| 阶段 | 内容 | 验收 |
|------|------|------|
| **P0 骨架** | ①契约库 + ②PluginManager + ③OpenRouter + ④选择器 | 写一个 demo 插件（toast 显示文件名）完成"点击文件→插件接管"闭环 |
| **P1 首发插件** | PDF 阅读器或媒体播放器（二选一，建议 PDF 更简单） | 真插件 APK 独立安装、可打开 PDF、崩溃不影响宿主 |
| **P2 动作面** | ⑤动作挂钩 + APK 提取插件 | 长按/多选出现"提取 APK"，导出到下载目录 |
| **P3 数据面** | ⑥导航 + 目录查询 API + 分类管理器 | 分类标签与文件列表联动 |
| **P4 生态** | 插件管理页 + 签名校验 + 文档/示例工程 | 三方开发者可按文档独立开发插件 |

---

## 8. 结论

1. **可行性：高**。现有 FileProvider + Intent 路由 + Path 抽象已具备插件化的数据面基础，
   真正要新建的是"契约层 + 管理器 + 路由决策"三件套，宿主改造点 9 处、总量可控。
2. **推荐路线：进程外 AIDL 插件（方案 B）**，以进程隔离换稳定性；Intent 轻集成（方案 A）
   作为零成本兜底已天然存在。
3. **五类目标插件**中四类可直接基于 FileProvider URI 实现，只有"文件分类管理器"
   需要宿主二期补充目录查询/标签存储 API。
4. **最大风险**是 URI 授权的时效管理与契约版本漂移（§5 #1/#4），需在契约库里
   一次性解决（每次 open 现场授权 + 版本握手）。
5. **首期建议**：P0 骨架 + PDF 阅读器插件打通样板，再决定是否投入分类管理器等重数据面插件。

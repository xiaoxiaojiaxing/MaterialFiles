# 质感文件增强版 · 代码结构分析

> 覆盖范围：MaterialFiles（原版，zhanghai/MaterialFiles）+ 本分支增强（WebDAV 重定向、OpenList 内嵌引擎）。
> 本文档为下一步插件系统改造的基线，先讲整体分层，再讲每层职责与关键文件。

---

## 1. 总体架构

```
┌───────────────────────────────────────────────────────────────┐
│  UI 层（app/.../filelist, storage, settings, ui, viewer...）    │
│  Activity/Fragment + ViewModel + LiveData/StateFlow            │
├───────────────────────────────────────────────────────────────┤
│  领域层（app/.../file, fileaction, filejob, navigation）        │
│  文件操作、异步任务、导航状态                                    │
├───────────────────────────────────────────────────────────────┤
│  存储抽象层（app/.../storage/Storage.kt 体系）                  │
│  OpenListStorage / WebDavServer / FtpServer / SmbServer / ...  │
├───────────────────────────────────────────────────────────────┤
│  文件系统 Provider 层（app/.../provider/*，Java NIO2 SPI）      │
│  local/linux/root/document/content/archive/                    │
│  webdav/ftp/sftp/smb/remote/…                                 │
├───────────────────────────────────────────────────────────────┤
│  网络/系统层                                                   │
│  dav4jvm（WebDAV）、SMBJ、SSHJ、Apache FtpServer、JNI syscall   │
├───────────────────────────────────────────────────────────────┤
│  内嵌 OpenList 核心（Go → gomobile AAR，openlistlib.*）         │
│  87 存储驱动 + 回环 WebDAV 端点（127.0.0.1:15244）              │
└───────────────────────────────────────────────────────────────┘
```

核心设计：**一切存储皆 Path**。不管是本地文件、SMB 还是 115 云盘，对上层 filelist 都是 `java8.nio.file.Path`，通过 NIO2 FileSystemProvider 统一读写。

---

## 2. 包结构逐层说明

### 2.1 app/（应用骨架）
| 包 | 职责 | 关键文件 |
|----|------|---------|
| `app/` | Application、初始化、Activity 基类 | `AppInitializers.kt`（OpenList 预热入口）、`AppActivity.kt` |
| `about/` | 关于页 | `AboutFragment.kt`（原作者/分支作者卡片） |
| `settings/` | 类型化偏好存储 | `Settings.kt`（`STORAGES` 等 SettingLiveData）、`ParcelValueSettingLiveData` |
| `theme/` `ui/` | 主题、通用控件 | `UnfilteredArrayAdapter`、`CoordinatorAppBarLayout` |
| `util/` | 扩展函数工具箱 | `ContextExtensions.getColorByAttr`、`ActionState` |

### 2.2 storage/（存储配置层，本分支增强重点）
每个「存储后端」一个配置实体 + 一套编辑 UI：

- **基类**：`Storage.kt` —— `id/customName/path/iconRes`，实现 Parcelable，被 `Settings.STORAGES`（Parcel）持久化。
- **原版存储**：`WebDavServer`、`FtpServer`、`SftpServer`、`SmbServer`、`DeviceStorage`、`DocumentTree`、`CloudSubdirectory`…
- **本分支新增**：
  - `OpenListStorage.kt` —— OpenList 驱动存储实体。`path` 指向核心回环 WebDAV 的 `dav/<mountPath>`，复用原版 WebDAV Provider，零新增文件系统代码。
  - `AddOpenListStorageActivity/Fragment.kt` —— 驱动选择页（87 驱动、中英搜索、ActivityResultContract 流程）。
  - `EditOpenListStorageActivity/Fragment/ViewModel.kt` —— 动态表单（由驱动元数据生成）、保存回写自动生成字段、必填校验、教程入口。
- **`Storages.kt`** —— 存储列表的增删改（写回 `Settings.STORAGES`）。

### 2.3 provider/（文件系统 Provider 层，最大子系统，251 文件）
Java NIO2 SPI：每种后端实现 `FileSystemProvider/FileSystem/Path/DirectoryStream/...`。

| 子包 | 后端 | 依赖 |
|------|------|------|
| `local/` `linux/` `root/` | 本机文件、Linux syscall（JNI `hiddenapi.c`/liblinux） | libc |
| `content/` `document/` | MediaStore、SAF | Android API |
| `archive/` | 压缩包（zip/7z/tar…） | commons-compress 等 |
| `webdav/` | WebDAV（**OpenList 文件访问也走这里**） | dav4jvm |
| `ftp/` `sftp/` `smb/` | FTP/SFTP/SMB | Apache FtpServer/SSHJ/SMBJ |
| `remote/` | 跨进程（客户端进程 → 服务进程）Binder | AIDL |
| `common/` | 通用实现基类（`FileSystemObject`、`AttributeView`…） | — |

**重定向感知补丁**（本分支）：`webdav/client/WebDavRedirectInterceptor.kt`、`HostRedirectResolver.kt` —— HTTP 301/302/303/307/308 跟随、真实端点发现、MOVE/COPY Destination 一致性；FTP/SFTP/SMB 在 `client` 层探测 `https://<host>/` 重定向。

### 2.4 filelist/、fileaction/、filejob/、fileproperties/（文件管理 UI）
- `filelist/`：文件列表页（面包屑、多选、排序、搜索入口）。
- `fileaction/`：剪切/复制/删除/压缩等动作。
- `filejob/`：异步任务（复制进度、通知栏）。
- `viewer/`：内置查看器（图片、文本、MIME 打开逻辑）——**插件系统的主要扩展点**。

### 2.5 navigation/、ftpserver/
导航抽屉数据源（存储条目、书签、应用入口）；内置 FTP 服务器（对外共享）。

---

## 3. OpenList 内嵌引擎（本分支核心改造）

### 3.1 数据流
```
用户填表 → EditOpenListStorageViewModel.save()
        → OpenListApi.upsertStorage(JSON)          [Kotlin → gomobile 绑定]
        → openlistlib.UpsertStorage()              [Go: op.CreateStorage/UpdateStorage]
        → driver.Init() 生成字段（令牌/验证ID）→ MustSaveDriverStorage 入库(SQLite)
        → 返回完整记录 JSON → 表单原地刷新
文件浏览 → OpenListStorage.path = webdav://127.0.0.1:15244/dav/<mount>
        → 原版 WebDAV Provider（Basic 认证 admin/生成密码）
        → 核心回环 WebDAV（internal/bootstrap 的 net/http + server/webdav.Handler）
        → internal/op + internal/fs → 各云盘驱动 API
```

### 3.2 Go 侧（openlist-core-src/openlistlib/）
| 文件 | 职责 |
|------|------|
| `runtime.go` | 生命周期：init/start/shutdown、事件回调、状态、JWT |
| `server.go` | 启动选项解析（local 模式） |
| `drivers.go` | `drivers.go` blank-import 全量注册 87 驱动；DriverNamesJson/DriverInfoJson |
| `storage.go` | UpsertStorage/DeleteStorage/SyncStorages（返回驱动处理后记录） |
| `settings.go` | 管理员密码设置（已去 cmd 依赖） |
| `admin.go` `common.go` | 管理令牌、日志桥（原绑定层） |
| `internal/bootstrap/run.go` | **逻辑层精简**：剥离 gin/S3/FTP/SFTP/QUIC/检索/多数据库，仅保留 LoadStorages+TaskManager+回环 WebDAV |

### 3.3 Kotlin 侧（app/.../openlist/）
| 文件 | 职责 |
|------|------|
| `OpenListRuntime.kt` | 核心单例：init/start、配置生成（config.json/jwt/密码）、日志桥 |
| `OpenListApi.kt` | 绑定调用封装（驱动清单/元数据/upsert/delete/sync） |
| `OpenListModels.kt` | DriverInfo/DriverItem 数据模型 |
| `OpenListI18n.kt` | 87 驱动名 + 150+ 字段 + 选项值中文映射 |
| `OpenListDocs.kt` | 驱动名 → doc.oplist.org.cn 教程页 slug 映射 |
| `OpenListGuideActivity.kt` | 教程 WebView（运行时加载，保持内容最新） |

---

## 4. 构建与产物

- **Gradle**：`app/build.gradle` —— minSdk 23 / target 36，abiFilters（当前 arm64-v8a + armeabi-v7a），release 开 R8+资源收缩，proguard 保护 `openlistlib.**`/storage 模型（Parcel 持久化类名不可混淆）。
- **AAR**：`scripts/build_openlist_aar.ps1`（需 Go 1.27+/NDK/javac）—— `gomobile bind -target=android/arm,android/arm64 -ldflags="-s -w"`，产物不入库（>100MB）。
- **原生**：`app/src/main/jni/hiddenapi.c`（hidden API 访问）+ CMake，全 ABI 通用。

---

## 5. 已知边界与风险（插件系统需关注）

1. **Storage 持久化用 Parcel**：新增 Storage 子类/字段必须 `@Parcelize` + 保持类名（R8 keepnames 已配）。
2. **OpenList 核心单端口**：127.0.0.1:15244 固定（可从 runtimeStatus 读回）；多实例需端口协商。
3. **Provider 注册在 `FileSystemProviders.kt`**：新协议需在此注册 SPI。
4. **viewer/MIME 打开逻辑**：目前内置（图片/文本/压缩），插件接管需在意图路由层挂钩。
5. **进程模型**：`provider/remote/` 允许 Provider 跨进程，插件若跑重任务可复用该通道。

# 质感文件增强版

[English](README.md)

[![Release](https://img.shields.io/github/v/release/xiaoxiaojiaxing/MaterialFiles)](https://github.com/xiaoxiaojiaxing/MaterialFiles/releases) [![License](https://img.shields.io/github/license/zhanghai/MaterialFiles?color=blue)](LICENSE)

**质感文件增强版** 是 [zhanghai/MaterialFiles](https://github.com/zhanghai/MaterialFiles) 的一个分支。它保留了原有的 Material Design 文件管理器，并在其基础上增强了重定向感知的网络存储支持（WebDAV、FTP、SFTP、SMB）、内置 OpenList 引擎（数十种网盘与对象存储后端直接接入）、全中文界面、从 OpenList 官方文档在线获取的添加教程，以及可扩展出媒体播放器、PDF 阅读器、代码编辑器等能力的进程外**插件系统**。

## 关于

Material Files 是一款开源的 Material Design Android 文件管理器。它以简洁、一致的界面管理本地文件、Root 权限文件、压缩包和网络存储。

本增强分支带来三项主要能力：

1. **重定向感知的网络存储**：当配置的主机名只是转发到另一个地址的前端时，应用会解析重定向并连接到实际生效的主机，而不是直接失败。这对于位于域名前端或 Cloudflare 式重定向之后的自托管服务尤其有用。
2. **内置 OpenList 存储**：应用内嵌了 [OpenList](https://github.com/OpenListTeam/OpenList) 核心，OpenList 支持的所有存储驱动（115 云、阿里云盘、百度网盘、OneDrive、Google Drive、S3 等等）都可以直接从"添加存储空间"对话框添加，并像本地目录一样浏览。
3. **插件系统**：进程外 AIDL 插件框架（[接口文档](docs/PLUGIN_API.zh-CN.md) · [开发指南](docs/PLUGIN_DEVELOPMENT.zh-CN.md)），三方 APK 可接入文件打开链路——仓库自带示例插件（文本查看器），以及社区音乐播放器 [Sur 增强分支](https://github.com/xiaoxiaojiaxing/Sur)（全面汉化）均实测跑通全流程。插件运行在独立进程（崩溃不影响宿主），文件经逐次授权的 `content://` URI 传递。

| 插件 | 说明 |
|------|------|
| [Sur 音乐播放器](https://github.com/xiaoxiaojiaxing/Sur) | 本地音乐播放（播放列表/后台播放/迷你播放器），界面全中文 |
| [留声机 Gramophone](https://github.com/xiaoxiaojiaxing/Gramophone) | 媒体库播放器（歌词/均衡器/文件夹浏览），界面全中文，**文件夹页可直接浏览播放质感文件的 WebDAV/OpenList 等存储空间** |
| plugin-sample | 参考实现（文本查看器），约 150 行 |

![Sur 播放器](docs/screenshots/sur_now_playing.png)

![留声机·文件夹页存储空间](docs/screenshots/gramophone_folder_storages.png)

## 主要功能

- **Material Design 界面**：面包屑导航、可自定义颜色、夜间模式以及可选的纯黑主题。
- **本地与 Root 文件管理**：浏览、复制、移动、重命名、删除和编辑文件；在可用时支持 Root 权限。
- **压缩包支持**：查看、提取和创建常见的压缩格式。
- **Linux 友好**：支持符号链接、文件权限和 SELinux 上下文。
- **网络存储**：
  - WebDAV（`dav` / `davs`），支持无验证、密码（Basic/Digest）或访问令牌（Bearer）认证。
  - FTP / FTPS、SFTP 和 SMB。
- **OpenList 云存储（内置）**：可添加 OpenList 支持的任意存储驱动——网盘（115 云、阿里云盘、百度网盘、123 盘、PikPak、迅雷、夸克、UC、微云等）、对象存储（S3、Azure Blob、B2、MinIO、腾讯云 COS、阿里云 OSS、华为云 OBS 等）以及远程/本地驱动。每个驱动提供由驱动元数据生成的专属配置表单（必填项红星标记、多步登录时自动生成并回填令牌/验证 ID、可在线查看对应驱动的官方添加教程）；文件通过内嵌核心的本地 WebDAV 端点浏览。
- **重定向感知连接**：
  - WebDAV：跟随 HTTP 301/302/303/307/308 重定向，包括 HTTPS → HTTP；保留 WebDAV 方法、请求体和查询字符串；当前端剥离原始路径前缀时，自动发现真实的 WebDAV 端点；使 MOVE/COPY 的 `Destination` 与实际生效主机保持一致。
  - FTP、SFTP 和 SMB：探测 `https://<host>/` 和 `http://<host>/`，跟随重定向，并将解析出的主机用于协议连接。每次新建连接时都会重新检测，以便捕获变更后的重定向目标。
- **凭据处理**：配置的凭据会复用到实际生效的主机；跨源时会先清除相关请求头，再重新认证。
- **坚实的技术基础**：Java NIO2 文件 API、LiveData/ViewModel，以及 Linux 系统调用（而非解析 `ls` 输出）。

## 安装

### 稳定安装包

从 [Releases 页面](https://github.com/xiaoxiaojiaxing/MaterialFiles/releases) 下载最新 APK（`MaterialFiles-v*-arm64-x86_64.apk`，arm64 + x86_64）并安装到 Android 设备。在应用商店之外安装时，请为所用的安装器允许安装未知来源应用。

上游项目也发布于 [Google Play](https://play.google.com/store/apps/details?id=me.zhanghai.android.files) 和 [F-Droid](https://f-droid.org/packages/me.zhanghai.android.files)。这些构建不包含本分支的重定向改动。

### 从源代码构建

环境要求：

- JDK 21
- Android SDK Platform 37.2
- Android SDK Build-Tools 37.0.0
- NDK 30.0.16248370
- CMake 3.22.1
- Android minSdk 23（Android 6.0 及以上）
- Go 1.24+ 与 `gomobile`（仅在需要重建内嵌 OpenList 绑定 `app/libs/openlistlib.aar` 时才需要；常规构建使用预编译 AAR 即可）

在 `local.properties` 中设置 `sdk.dir`，然后运行：

```bash
./gradlew assembleDebug
```

APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。

运行单元测试：

```bash
./gradlew testDebugUnitTest
```

## 使用方法

1. 打开 Material Files，按提示授予存储权限。在 Android 11 及以上，完整的本地文件管理需要"所有文件访问"权限。
2. 打开导航抽屉，选择 **添加存储**。
3. 选择存储类型：
   - **WebDAV**：填写主机、端口、路径、协议（`dav` 或 `davs`）和验证方式。对于会重定向的前端，保留你在浏览器中常用的主机名和路径即可，应用会自动解析重定向。
   - **FTP / SFTP / SMB**：填写主机、端口、路径/共享名、用户名和凭据。若主机名存在重定向，应用会连接到解析出的主机，同时保留你配置的服务端口。
   - **OpenList 存储**：从列表（可搜索）中选择任意网盘或对象存储驱动，填写该驱动的配置表单（Cookie、访问密钥、存储桶设置等），设置挂载路径并保存。存储会出现在导航抽屉中，可以像本地目录一样浏览。
4. 点击 **连接并添加**。连接成功后，存储会出现在导航抽屉中，可以像本地目录一样浏览。

## 配置要求

- **Android 版本**：6.0（API 23）或更高。
- **网络访问**：设备必须能够同时访问配置的主机和重定向目标。
- **明文流量**：WebDAV 重定向到纯 HTTP 属于有意支持的行为。应用清单允许明文流量；请仅对可信服务器使用。
- **WebDAV 认证**：
  - 无：不发送凭据。
  - 密码：Basic 或 Digest，取决于服务器的质询方式。
  - 访问令牌：以 `Authorization: Bearer <token>` 的形式发送到实际生效的主机。
- **FTP/SFTP/SMB 的重定向行为**：仅将主机替换为重定向结果；端口保持为你配置的服务端口，因为 HTTP 重定向中的端口属于 HTTP 前端。
- **权限**：网络存储不需要"所有文件访问"权限，但新版 Android 上的本地文件管理需要。

## 已知限制

- FTP、SFTP 和 SMB 没有原生的 HTTP 式重定向。它们的重定向支持依赖同一主机名上的 HTTP(S) 前端。
- 认证凭据会被发送到重定向目标主机。请只配置你信任的存储。
- 本分支未实现 SMB DFS 引用。

## 贡献

欢迎贡献代码。

1. Fork 本仓库，并从 `master` 创建主题分支。
2. 做出聚焦的修改，并在可行时添加或更新单元测试。
3. 提交前运行 `./gradlew testDebugUnitTest assembleDebug`。
4. 发起 Pull Request，说明问题、修复方式以及你是如何验证的。

报告问题时，请提供存储类型、Android 版本、应用版本、配置参数（不含密钥）以及确切的错误信息。翻译改进欢迎通过上游 Transifex 项目进行，并应尽可能提交给上游。

## 许可证

本项目采用 [GNU General Public License v3.0 或更高版本](LICENSE) 许可。上游版权归 Hai Zhang 及贡献者所有。

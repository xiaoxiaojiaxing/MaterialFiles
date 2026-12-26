# 质感文件增强版 (Material Files Enhanced)

[中文版](README_zh-CN.md)

[![Release](https://img.shields.io/github/v/release/xiaoxiaojiaxing/MaterialFiles)](https://github.com/xiaoxiaojiaxing/MaterialFiles/releases) [![License](https://img.shields.io/github/license/zhanghai/MaterialFiles?color=blue)](LICENSE)

**质感文件增强版** (Material Files Enhanced) is a fork of [zhanghai/MaterialFiles](https://github.com/zhanghai/MaterialFiles). It keeps the original Material Design file manager and enhances redirect-aware network storage (WebDAV, FTP, SFTP, SMB), built-in OpenList storage, a fully localized Chinese UI, official OpenList setup guides, and native audio playback. The out-of-process plugin system remains available for other extensions.

## About

Material Files is an open source Material Design file manager for Android. It manages local files, root-access files, archives and network storages with a clean, consistent interface.

This enhanced fork adds four major capabilities:

1. **Redirect-aware network storage**: when a configured hostname redirects to another address, the app resolves the redirect and connects to the effective host instead of failing.
2. **Built-in OpenList storage**: the [OpenList](https://github.com/OpenListTeam/OpenList) core is embedded in the app, so supported storage drivers can be added directly and browsed like local directories.
3. **Native audio playback**: select audio files in local, WebDAV, FTP, SFTP, SMB or OpenList directories to play them with a same-folder queue, background playback, system media controls and notifications. Playback streams through the host file provider instead of copying entire remote files first.
4. **Extension plugin system**: an out-of-process AIDL framework ([API docs](docs/PLUGIN_API.zh-CN.md) · [development guide](docs/PLUGIN_DEVELOPMENT.zh-CN.md)) remains available for text viewers and other extensions; audio playback no longer requires an external player APK.

## Main features

- **Material Design interface**: breadcrumbs, customizable colors, night mode and optional true black theme.
- **Local and root file management**: browse, copy, move, rename, delete and edit files; root access where available.
- **Archive support**: view, extract and create common compressed formats.
- **Linux-aware**: symbolic links, file permissions and SELinux context.
- **Network storages**:
  - WebDAV (`dav` / `davs`) with none, password (Basic/Digest) or access token (Bearer) authentication.
  - FTP / FTPS, SFTP and SMB.
- **OpenList cloud storages (built-in)**: add any storage driver supported by OpenList — cloud drives (115 Cloud, Aliyun Drive, Baidu Netdisk, 123 Pan, PikPak, Thunder, Quark, UC, Weiyun and more), object storages (S3, Azure Blob, B2, MinIO, Tencent COS, Alibaba OSS, Huawei OBS and more), and remote/local drivers. Each driver provides its own configuration form generated from the driver metadata (required fields marked, multi-step login flows with auto-filled tokens/verification IDs, and an online setup guide per driver); files are browsed through the embedded core's local WebDAV endpoint.
- **Redirect-aware connections**:
  - WebDAV: follows HTTP 301/302/303/307/308 redirects, including HTTPS → HTTP; preserves WebDAV methods, request bodies and query strings; discovers the real WebDAV endpoint when a front end strips the original path prefix; keeps MOVE/COPY `Destination` consistent with the effective host.
  - FTP, SFTP and SMB: probes `https://<host>/` and `http://<host>/`, follows redirects, and uses the resolved host for the protocol connection. Re-checks on every new connection so changed redirect targets are picked up.
- **Credentials**: configured credentials are reused for the effective host, with cross-origin headers cleared before re-authentication.
- **Built-in audio playback**: play audio files or same-folder queues directly; a Media3 playback service provides background and system media controls while the existing NIO2 storage/FileProvider streams local and remote files.
- **Solid foundation**: Java NIO2 file API, LiveData/ViewModel, and Linux syscalls rather than parsing `ls` output.

## Installation

### Stable package

Download the APK matching your device CPU architecture (arm64-v8a or armeabi-v7a) from the [Releases page](https://github.com/xiaoxiaojiaxing/MaterialFiles/releases) and install it on an Android device. When installing outside a store, allow installation from unknown sources for the installer you use.

The upstream project is also available on [Google Play](https://play.google.com/store/apps/details?id=me.zhanghai.android.files) and [F-Droid](https://f-droid.org/packages/me.zhanghai.android.files). Those builds do not contain this fork's redirect changes.

### Build from source

Requirements:

- JDK 21
- Android SDK Platform 37.2
- Android SDK Build-Tools 37.0.0
- NDK 30.0.16248370
- CMake 3.22.1
- Android minSdk 23 (Android 6.0+)
- Go 1.24+ and `gomobile` (only needed to rebuild the embedded OpenList binding `app/libs/openlistlib.aar`; a prebuilt AAR works for normal builds)

Set `sdk.dir` in `local.properties`, then run:

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

Run unit tests with:

```bash
./gradlew testDebugUnitTest
```

## Usage

1. Open Material Files and grant storage access when prompted. On Android 11+, all-files access is required for full local file management.
2. Open the navigation drawer and select **Add storage**.
3. Choose the storage type:
   - **WebDAV**: enter host, port, path, protocol (`dav` or `davs`) and authentication method. For redirecting front ends, keep the hostname and path you normally use in a browser; the app resolves the redirect automatically.
   - **FTP / SFTP / SMB**: enter host, port, path/share, username and credentials. If the hostname redirects, the app connects to the resolved host while keeping the service port you configured.
   - **OpenList storage**: pick any cloud drive or object-storage driver from the list (searchable), fill in the driver's configuration form (cookies, access keys, bucket settings and so on), set a mount path and save. The storage appears in the navigation drawer and can be browsed like a local directory.
4. Tap **Connect and add**. Once connected, the storage appears in the navigation drawer and can be browsed like a local directory.

## Configuration requirements

- **Android version**: 6.0 (API 23) or newer.
- **Network access**: the device must be able to reach both the configured host and the redirect target.
- **Cleartext traffic**: WebDAV redirects to plain HTTP are supported intentionally. The app manifest permits cleartext traffic; use this only with trusted servers.
- **WebDAV authentication**:
  - None: no credentials are sent.
  - Password: Basic or Digest, depending on the server challenge.
  - Access token: sent as `Authorization: Bearer <token>` to the effective host.
- **FTP/SFTP/SMB redirect behavior**: only the host is replaced by the redirect result; the port remains the one configured for the service because the port in an HTTP redirect belongs to the HTTP front end.
- **Permissions**: network storage does not require all-files access, but local file management does on recent Android versions.

## Known limitations

- FTP, SFTP and SMB do not have native HTTP-style redirects. Their redirect support relies on an HTTP(S) front end on the same hostname.
- Authentication credentials are sent to the redirect target host. Only configure storages you trust.
- SMB DFS referrals are not implemented by this fork.

## Contributing

Contributions are welcome.

1. Fork this repository and create a topic branch from `master`.
2. Make focused changes and add or update unit tests where practical.
3. Run `./gradlew testDebugUnitTest assembleDebug` before submitting.
4. Open a pull request describing the problem, the fix and how you verified it.

Please report bugs with the storage type, Android version, app version, configured parameters (without secrets) and the exact error message. Translation improvements are welcome through the upstream Transifex project and should be sent upstream when possible.

## License

This project is licensed under the [GNU General Public License v3.0 or later](LICENSE). Upstream copyright belongs to Hai Zhang and contributors.

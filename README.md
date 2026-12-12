# ntfy (TeaCat)

[下载最新 APK](https://github.com/teacat99/ntfy-android/releases/latest) · [上游项目](https://github.com/binwiederhier/ntfy-android) · [测试说明](TESTING.md)

这是 teacat99 独立维护的 ntfy Android 客户端，使用 F-Droid 构建变体，无需 Firebase。发布渠道为本仓库的 GitHub Releases。最低系统版本为 Android 8.0，应用包名为 `io.github.teacat99.ntfy`。

## 安装和迁移

1. 下载同一版本的 APK 和 `SHA256SUMS`，在下载目录运行 `sha256sum -c SHA256SUMS` 核对文件。
2. 旧版和官方版可与 TeaCat 版共存。如需迁移，在原应用的设置中选择“备份到文件”，在 TeaCat 版中选择“从文件恢复”。备份可能包含账户和证书信息，请妥善保管。
3. 确认订阅能收到消息，再决定是否保留旧应用。使用 UnifiedPush 的应用可能需要重新选择分发器。早期版本的备份未包含保活选项，请在设置中重新选择。

TeaCat 版 APK 签名证书的 SHA-256 指纹为 `07e497c918ec9d3566abfd0f24d363f675f873ea179777a9cb95feee0b4dc38e`。可用 Android SDK 中的 `apksigner verify --print-certs <apk>` 核对。

## 后台收信

- JSON 和 WebSocket 连接失败时先快速重试，再逐步延长间隔。切换网络后会重新连接。
- 即使没有精确闹钟权限，WebSocket 也会重试。设备休眠时可能延迟。
- “增强后台可靠性”和“从最近任务隐藏”可独立开启，默认均关闭。增强模式会检查即时订阅，跳过已连接和仍在等待重试的连接。两次检查至少间隔五分钟，执行时间取决于 Android 后台调度。此功能不能保证应用被强行停止后仍能收信。

## 本地构建

使用 JDK 17、Android SDK Platform 36 和 Build Tools 36.0.0。将 `ANDROID_HOME` 指向 SDK 目录。

```sh
./gradlew :app:testFdroidDebugUnitTest :app:lintFdroidDebug :app:assembleFdroidDebug
./gradlew :app:assembleFdroidRelease
```

持续集成只测试和构建未签名包。维护者在本机运行 `scripts/sign-fdroid.sh` 生成签名 APK 和 `SHA256SUMS`，输出目录为 `releases/v<版本号>/`。脚本使用 `NTFY_KEYSTORE`、`NTFY_PASSWORD_FILE` 和 `NTFY_KEY_ALIAS` 指定的密钥库、口令文件和别名，默认值见脚本。后续发布需沿用同一密钥并递增 `versionCode`。不要向仓库提交私钥或口令。

## Translations
We're using [Weblate](https://hosted.weblate.org/projects/ntfy/) to translate the ntfy Android app. We'd love your participation.

<a href="https://hosted.weblate.org/engage/ntfy/">
<img src="https://hosted.weblate.org/widgets/ntfy/-/multi-blue.svg" alt="Translation status" />
</a>

## License
Made with ❤️ by [Philipp C. Heckel](https://heckel.io), distributed under the [Apache License 2.0](LICENSE).

Thank you to these fantastic resources:
* [RecyclerViewKotlin](https://github.com/android/views-widgets-samples/tree/main/RecyclerViewKotlin) (Apache 2.0)
* [Just another Hacker News Android client](https://github.com/manoamaro/another-hacker-news-client) (MIT)
* [Android Room with a View](https://github.com/googlecodelabs/android-room-with-a-view/tree/kotlin) (Apache 2.0)
* [Firebase Messaging Example](https://github.com/firebase/quickstart-android/blob/7147f60451b3eeaaa05fc31208ffb67e2df73c3c/messaging/app/src/main/java/com/google/firebase/quickstart/fcm/kotlin/MyFirebaseMessagingService.kt) (Apache 2.0)
* [Designing a logo with Inkscape](https://www.youtube.com/watch?v=r2Kv61cd2P4)
* [Foreground service](https://robertohuertas.com/2019/06/29/android_foreground_services/)
* [github/gemoji](https://github.com/github/gemoji) (MIT) for as data source for an up-to-date [emoji.json](https://raw.githubusercontent.com/github/gemoji/master/db/emoji.json) file
* [emoji-java](https://github.com/vdurmont/emoji-java) (MIT) has been stripped and inlined to use the emoji.json file

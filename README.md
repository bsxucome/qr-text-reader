# 扫码读文本

用 Android 手机读取二维码，在应用内查看和复制文字。适合用 **Psytec QR Code Editor** 在电脑上生成二维码，再把文字交给手机使用。

## 使用 Psytec QR Code Editor 时遇到的痛点

用手机自带相机扫电脑上的二维码时，遇到网址可能会直接打开浏览器。如果文字放在网址参数里，而网页又没有把参数展示出来，就只能从地址栏找内容。中文有时显示成一串 `%E8%…`，多行文字也很难直接选中、核对和复制。电脑上的 Psytec 本身支持生成二维码、读取二维码图片和识别屏幕上的二维码。[Psytec QR Code Editor 官方说明](https://psytec.co.jp/freesoft/01/)

## 扫码读文本能做什么

- **应用内查看和复制。** 纯文字扫码后直接显示，保留换行。可以长按选取一部分，也可以点「复制文本」，看到「复制成功」提示后粘贴到其他应用。
- **展开网址里的文字。** 自动解码常见的网址参数和片段，原始内容也可展开查看和复制。
- **支持相机和二维码图片。** 对准电脑屏幕即可扫码。已经保存二维码截图时，点首页右上角的「导入图片」。
- **本地识别。** 扫码、文字解析和复制都在手机上完成，可离线使用。

## 运行效果

下图使用模拟器中的相机画面和示例二维码。

| 相机扫码 | 查看并复制多行文字 |
| --- | --- |
| ![首页取景框和右上角的图片导入入口](docs/images/scan.png) | ![结果页显示多行中文和复制文本按钮](docs/images/result.png) |

## 快速使用

1. 打开 [GitHub Releases](https://github.com/bsxucome/qr-text-reader/releases/latest)，下载 APK 并安装到 Android 6.0 或更高版本的手机上。
2. 在电脑上打开 Psytec QR Code Editor，切到「文本」选项卡，输入要传到手机的内容，让二维码显示在电脑屏幕上。
3. 在手机上打开「扫码读文本」，授权相机后对准二维码。已有二维码图片时，点右上角「导入图片」并选择文件。
4. 在结果页点「复制文本」。需要包含完整网址时，可以展开「查看原始内容」；若显示多个提取项，也可以逐项复制。

## 从源码构建

Windows 上准备 JDK 17、Android SDK Platform 35 和 Android SDK Build-Tools 36.0.0。确保 `JAVA_HOME` 指向 JDK 17。脚本会读取 `ANDROID_SDK_ROOT` 或 `ANDROID_HOME`，也可以传入自己的 SDK 路径。

```powershell
git clone https://github.com/bsxucome/qr-text-reader.git
cd qr-text-reader
.\build.ps1
```

SDK 安装在自定义位置时，可运行 `.\build.ps1 -SdkRoot 'D:\Android'`。首次构建会下载并校验 ZXing Core 3.5.4，并生成本地调试签名。构建结果在 `build/qr-text.apk`，适合安装到模拟器或测试设备。已有正式版的手机请使用 Releases 里的 APK 升级。

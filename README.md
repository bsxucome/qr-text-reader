# 扫码读文本 · Psytec QR Code Editor 配套工具

用手机相机扫 Psytec QR Code Editor 生成的二维码时，放在网址参数里的文字可能只显示在地址栏。
本项目--**扫码读文本**会在 Android 应用内展开这些文字，保留换行，方便一键复制。支持离线扫码和导入二维码图片。

[下载 Android APK](https://github.com/bsxucome/qr-text-reader/releases/latest) · [Psytec QR Code Editor 官网](https://psytec.co.jp/freesoft/01/)

## 快速使用

1. 在 Android 6.0 或更高版本的手机上安装 APK。
2. 在电脑上的 Psytec QR Code Editor 里生成二维码。
3. 用「扫码读文本」扫描屏幕，或点「导入图片」，再点「复制文本」。在取景框内可双指缩放，双击可快速切换倍率。

## 运行效果

| 扫码 | 查看和复制 |
| --- | --- |
| <img src="docs/images/scan.png" width="230" alt="取景框和右上角的导入图片入口"> | <img src="docs/images/result.png" width="230" alt="扫码结果与复制文本按钮"> |

<details>
<summary>从源码构建</summary>

Windows 上需要 JDK 17、Android SDK Platform 35 和 Build-Tools 36.0.0。将 `JAVA_HOME` 指向 JDK 17。

```powershell
git clone https://github.com/bsxucome/qr-text-reader.git
cd qr-text-reader
.\build.ps1 -SdkRoot 'D:\Android'
```

换成实际 SDK 路径。构建产物为 `build/qr-text.apk`，采用本地调试签名。

</details>

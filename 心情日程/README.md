# 心情日程 1.3
Android 心情与日记应用。通过表情日历查看每日心情，使用快捷表情或手绘表情记录感受，并可展开完整日记。当天卡片支持滑动切换日期和展开记录。
## 构建
Windows 下准备 JDK 和 Android SDK（platforms/android-35、build-tools/35.0.1），设置 JAVA_HOME 和 ANDROID_HOME，或向 build.ps1 传入 Jdk、Sdk 路径；在本目录运行 .\build.ps1。脚本生成测试签名的 1.3 APK，原型签名不适合正式发布。

1.3 已在 Android 15 模拟器安装，测试过草稿恢复和交互；实际设备兼容性仍待验证。
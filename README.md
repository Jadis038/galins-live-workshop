<div align="center">

# Галин的实况工坊 · Galina Live Workshop

**简体中文** | [English](README.en.md)

[![Release](https://img.shields.io/badge/Release-v3.9-007AFF?style=flat-square)](../../releases/latest)
[![Android](https://img.shields.io/badge/Android-5.0%2B%20(API%2021--36)-34C759?style=flat-square)](../../releases/latest)
[![License](https://img.shields.io/badge/License-GPL--3.0-5856D6?style=flat-square)](LICENSE)
[![Offline](https://img.shields.io/badge/100%25%20Offline-No%20Ads-FF375F?style=flat-square)](#)

**纯本地、永久免费、无广告的安卓实况照片（Live Photo / Motion Photo / 动态照片）制作与拆解工具**  
支持视频转实况、自定义封面与裁剪时长、多品牌相册原生识别，以及单文件实况无损拆解。

**作者：Галин，软件图标：Ho Wing Own**  
**由 DeepSeek / Gemini 系列AI 开发**

</div>

---

## 实机运行截图

> 实拍于 **Samsung Galaxy S24 Ultra（SM-S9280 · Android 17 · 1440×3120）**，v3.9 Apple Liquid Glass（液态玻璃）界面。

| 首页空态 | 时间轴与封面工作台 | 液态玻璃导出设置 | 多品牌格式选择弹窗 |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/01_home.png" width="210" alt="首页空态" /> | <img src="docs/screenshots/02_editor.png" width="210" alt="时间轴与封面工作台" /> | <img src="docs/screenshots/03_settings.png" width="210" alt="液态玻璃导出设置" /> | <img src="docs/screenshots/04_format_picker.png" width="210" alt="多品牌格式选择弹窗" /> |

---

## 一、核心功能

### 1. 视频 → 实况照片（Video to Live Photo / Motion Photo）

- **快捷导入**：右上角「选视频」或直接轻点空预览区，直达相册选片；支持 MP4 / MOV / MKV 等格式（H.264、H.265/HEVC、AV1 等）。
- **可视化时间轴与精准微调**：
  - 拖动左右玻璃把手裁剪导出区间，**拖动把手时实时预览切点画面**；
  - 拖动中段可整条平移区间（长度不变）；
  - `±1 秒 / ±1 帧` 按钮支持**长按连续微调**并附带细腻触感反馈（Haptics）。
- **时长预设**：**完整视频（默认）/ 3 秒 / 5 秒 / 10 秒**，通过滑动玻璃分段控件一键切换。选中 3/5/10 秒后区间自动设为该长度（实取 2.9/4.9/9.9 秒留出容器余量），且**只能更短、不能更长**。
- **自定义封面帧**：
  - 点击「设为封面」锁定当前帧，或点击「上传封面」导入本地图片；
  - 预览区左上胶囊实时显示锁定状态与旋转角度——**轻点查看锁定封面，长按取消锁定**；
  - 封面支持 90° 旋转、以及带三分法辅助线和实时像素尺寸胶囊的框选裁切。
- **画质 / 封面 / 音频**：
  - 画质：**原画质（与源视频同码率）/ 低画质（≈50% 码率）**，按目标码率导出，不偷压码率；
  - 封面分辨率：默认跟随视频；上传自定义封面图时可选「保持原分辨率」；
  - 音频：**原声 / 静音 / 自定义音频（实验性，支持裁剪起止区间）**。
- **多品牌自动适配**：自动识别手机品牌并匹配对应封装结构（OPPO·一加·真我 / vivo·iQOO / 小米·Redmi·POCO / 三星 Galaxy / 荣耀·华为 / 谷歌 Pixel·索尼 Xperia·魅族），亦可点击「格式」行在自定义液态玻璃弹窗中手动切换。

### 2. 实况照片拆解（Motion Photo Extractor）

- 右上角「选实况」→ 从相册选一张实况照片 → 自动识别品牌与封装格式；
- 按**原分辨率**无损拆出封面图（字节级拷贝，不重压）与内嵌 MP4 视频；
- 两者分别写入相册 `DCIM/LivePhoto/`；拆解页同步采用 Apple Liquid Glass 全屏界面。

### 3. 所见即所得预览

- 点击预览区底部悬浮「预览实况」，按与导出完全一致的参数转码（失败回退无损转封装）并在深色光学预览框内就地播放；
- 播放中随时点击「停止预览」或按系统返回键中断。

### 4. Apple Liquid Glass（液态玻璃）界面与性能优化

- **零依赖原生光学渲染**：1/8 缩放双遍模糊 + 1.04× 背景透镜折射放大 + 顶部高光 + 底部内反射 + 斜向菲涅尔（Fresnel）亮边；
- **主色调自适应光感背景**：随载入的视频或封面平滑切换氛围光斑色调；
- **120Hz 流畅度优化**：`WeakReference` O(1) 背景缓存、渐变着色器与 `RectF` 复用，大幅减少滚动时的 GC 抖动；
- **全屏无界主题 + 智能返回键**：适配透明状态栏/导航栏（Android 5.0–17），返回键优先退出框选裁切或停止预览。

### 5. 应用内更新

- 启动时检查 GitHub 仓库的 `version.json`：**默认优先走镜像**（`gh-proxy` / `ghfast` / `ghproxy` / `jsDelivr`），**检测到 VPN 时自动优先走 GitHub 直连**；
- APK 下载遵循相同顺序；发现新版本弹窗询问，**用户同意后**才下载安装；也可**长按底部「导出实况」**手动检查更新。

---

## 二、快速上手

### 安装

1. 前往 [Releases](../../releases/latest) 下载最新版 `GalinaLiveWorkshop-v3.9.apk`（约 0.8 MB）；
2. 允许「安装未知应用」并完成安装；
3. 首次打开建议授予「所有文件访问权限」（用于稳定读取任意目录视频与写入相册）。

### 制作一张实况照片

1. 轻点空预览区或右上角「选视频」，从相册选择视频；
2. 在时间轴拖动把手裁剪区间（支持实时切点预览），点按或长按 `±1 秒 / ±1 帧` 精确定位；
3. 点「设为封面」锁定当前帧，或点「上传封面」选本地图片（可旋转、三分法框选裁切）；
4. 在下方「导出设置」通过滑动玻璃分段控件调整时长、画质、封面与音频，并在「格式」行确认输出格式；
5. 点底部悬浮「导出实况」→ 完成后可在相册 `DCIM/LivePhoto/` 直接长按播放实况。

### 拆解一张实况照片

1. 点击右上角「选实况」→ 选择实况照片；
2. 查看识别到的格式、封面分辨率/大小、内嵌视频与偏移量；
3. 点击「拆解并保存到相册」即可导出原分辨率封面与视频。

---

## 三、机型与格式兼容性

### A. 真机实拍样本（逐字节对齐验证）

| 机型 | 系统 | 输出格式 | 拆解 |
| --- | --- | --- | --- |
| OPPO Find X10 Pro Max | ColorOS 17 | ✅ 适配 OPPO·一加·真我 | ✅ 含 HDR GainMap 前置项 |
| Redmi K80 | HyperOS | ✅ 适配 小米·Redmi·POCO | ✅ |
| Redmi Note12 Turbo | MIUI/HyperOS（旧版 MicroVideo） | ✅ | ✅ |
| vivo X200 Pro mini（3 张样本） | OriginOS | ✅ 适配 vivo·iQOO | ✅ |
| 三星 Galaxy S24 Ultra（HEIC 版 / 实机调试） | One UI（Android 16/17） | ✅ 适配 三星 Galaxy | ✅ 通过 `mpvd` 盒 |
| iPhone 18 Pro / Pro Max（微信「实况+原图」转封装） | iOS | 文件已转为 OPPO 容器 | ✅ |
| 华为阔直板（微信「实况+原图」转封装） | HarmonyOS | 文件已转为 OPPO 容器 | ✅ |

> 关于微信：安卓端微信发送「实况 + 原图」时，会把 iPhone / 华为的实况重新封装成 OPPO 的 OLive 容器（XMP 中 `MotionPhotoOwner="oplus"`），因此 OPPO 格式兼容面非常广。

### B. 结构复刻验证（字节布局与原厂规范一致）

| 品牌 | 格式要点 | 导出 | 拆解 |
| --- | --- | --- | --- |
| 荣耀 / 华为（原生） | 尾部 60 字节 `LIVE_` 尾标，无 XMP | ✅（未真机测试） | ✅ |
| 三星 Galaxy（JPEG 版） | Google 风格 XMP + 92 字节 SEF 尾块 | ✅ | ✅ |
| 谷歌 Pixel | Google Motion Photo 1.0 | ✅ | ✅ |
| 索尼 Xperia | 官方声明遵循 Motion Photo 1.0 | ✅ | ✅ |
| 魅族 Flyme | 按 Google 标准尝试（未验证） | ⚠️ 未验证 | ⚠️ 未验证 |
| 一加 / realme / iQOO | 与 OPPO / vivo 同源 | ✅ | ✅ |

### C. 暂不支持的情况

| 机型 / 情况 | 原因 |
| --- | --- |
| **努比亚 / 红魔** | 全网无公开格式证据，也无真机样本，不做猜测性适配；导出时提示「该品牌暂未适配」 |
| **iPhone 单文件 HEIC 实况** | iOS 实况为「HEIC + 独立 MOV」双文件，单文件 HEIC 内无视频 item，仅可导出封面 |
| 华为 HarmonyOS NEXT HEIC 动态照片 | 使用 HEIF 私有封装，暂未适配 |

---

## 四、技术要点（开发者向）

### 各品牌封装对照

| 品牌 | 元数据 | 尾标 |
| --- | --- | --- |
| OPPO / 一加 / 真我 | 大端 EXIF `UserComment=Oplus_8388608` + XMP（GCamera + OpCamera） | 190 字节 OLive 尾块 |
| vivo / iQOO | 大端 EXIF + XMP（VCamera） | 460 字节 `uuid` 盒（`cameralbum!`） |
| 小米（新版）/ Google / 索尼 / 魅族 | XMP Container（Primary + 视频两项） | 无 |
| 小米（旧版） | XMP `MicroVideoOffset` | 无 |
| 三星 Galaxy | Google 风格 XMP + MPF | 92 字节 SEF 尾块 |
| 荣耀 / 华为 | **无 XMP、无 MPF** | 60 字节尾标：`v6_f{n}` / `{封面帧}:{总帧数}` / `LIVE_{MP4大小+20}` |

### 命令行构建（无需 Gradle / AndroidX）

```powershell
# 需要 JDK 17/21、Android SDK build-tools 36、platform android-36
powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
# 产物：build\LivePhotoStudio-<版本>.apk
```

`build.ps1` 依次执行 `aapt2 compile / link` → `javac` → `d8` → `zipalign` → `apksigner`；路径含中文或西里尔字符时自动使用系统临时纯 ASCII 目录构建并拷回。

### 应用内更新清单 `version.json`

```json
{
  "versionCode": 30,
  "versionName": "3.9",
  "apkUrl": "https://github.com/Jadis038/galins-live-workshop/releases/download/v3.9/GalinaLiveWorkshop-v3.9.apk",
  "apkMirror": "https://gh-proxy.com/https://github.com/Jadis038/galins-live-workshop/releases/download/v3.9/GalinaLiveWorkshop-v3.9.apk",
  "size": "811 KB",
  "changelog": "更新说明"
}
```

客户端默认优先走镜像（`gh-proxy` → `ghfast` → `ghproxy` → `jsDelivr`），最后 GitHub 直连兜底；检测到 VPN 时优先走 GitHub 直连（`raw.githubusercontent` / GitHub API），镜像兜底。

---

## 五、开源协议与法律声明

本项目采用 **GNU General Public License v3.0（GPL-3.0）**，全文见 [LICENSE](LICENSE)。

- 实况照片格式为多品牌逆向分析成果，GPL-3.0 可防止被闭源套壳并保障改进回流社区；如需非商业闭源或更宽松授权，可联系作者协商。
- 本项目为个人开源工具，与 OPPO、vivo、小米、三星、荣耀、华为、谷歌、索尼、苹果等厂商**无任何隶属或合作关系**，不包含任何厂商私有代码、SDK 或密钥。
- 请仅处理你拥有合法权利的照片与视频，严禁用于伪造证据或侵犯他人合法权益；本软件按「现状」提供，建议对重要原始素材保留备份。
- **隐私**：不上传、不收集任何照片、视频或个人信息；除「检查更新」外零网络请求。

---

## 六、更新日志

| 版本 | 日期 | 内容 |
| --- | --- | --- |
| **v3.9** | 2027-01-03 | 优化液态玻璃引擎（背景缓存、着色器/`RectF` 复用、底部内反射）；新增**自定义高对比度液态玻璃格式选择弹窗与音频裁剪弹窗**；新增**长按 `±1 秒 / ±1 帧` 连续微调**、**拖动裁剪把手实时预览切点帧**、**触感反馈**、**封面锁定胶囊轻点回看/长按解锁与旋转角度指示**、**智能返回键**与滚动渐隐边缘；在三星 S24 Ultra（Android 17）实机验证通过；新增中英双语 README 与实机运行截图 |
| v3.8 | 2026-12-28 | 全面重构 UI 易用性与 Apple Liquid Glass（液态玻璃）视觉：原生实时模糊折射与菲涅尔亮边、主色调自适应光感背景、全屏无界主题与统一矢量图标；空态可轻点选视频，导出设置改用滑动玻璃分段控件；同步重构实况拆解页；修正自定义音频失败回退提示文案 |
| v3.7 | 2026-12-07 | 更新机制调整：默认走镜像（gh-proxy/ghfast/ghproxy/jsDelivr），检测到 VPN 时优先 GitHub 直连；APK 下载同样遵循该顺序 |
| v3.6 | 2026-12-07 | 新增音频三态（原声/静音/自定义音频+裁剪）；画质改为原画质/低画质并按目标码率导出；封面支持保持原分辨率；选视频/封面/实况/音频均直接打开相册；修复选完视频不出现、预览需两次、预览与导出不一致 |
| v3.4 | 2026-11-28 | 修复部分视频导出无声（AAC 采样率解析）、预览无法播放；抽帧改为按目标尺寸解码，导入/拖动大幅提速；时长预设实取 2.9/4.9/9.9 秒 |
| v3.2 | 2026-11-28 | 新增 5 秒 / 10 秒时长预设；预设自动设定时间轴长度且只能更短；支持整条拖动裁剪区间 |
| v3.1 | 2026-11-28 | 应用内检查更新（启动自动检查 + 镜像回退）；「选视频」「上传封面」改为打开相册 |
| v2.7–v2.8 | 2026-11-28 | 新增「实况拆解」并重写拆解器（EOI 边界修复、EXIF 品牌识别、64 位 mdat、厂商尾标裁剪） |
| v2.0–v2.6 | — | 时间轴裁剪、打点器、荣耀/华为与 Google/索尼格式支持、努比亚暂不支持提示、液态玻璃 UI 雏形等 |

---

## 七、致谢

- 软件图标：**Ho Wing Own**
- 测试支持：阿舍儿、对方正在输入…、猫沐恋风、无暇之人、野原新之助
- 封面随心挑，时长随心改；Галин 制作，永久免费

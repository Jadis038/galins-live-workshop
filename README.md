# Галин的实况工坊 · Galina Live Workshop

**作者：Галин，软件图标：Ho Wing Own**

**由 DeepSeek v4.1 Flash 开发**

一个纯本地运行的安卓实况照片（Live Photo / Motion Photo）工具箱：把任意视频做成各品牌相册都能识别的实况照片，也能把收到的实况照片拆回「封面 + 视频」。

- 无需联网即可完成全部导出/拆解（只有「检查更新」会联网）
- 无广告、无账号、无遥测、不上传任何照片
- 体积 0.7 MB，最低支持 Android 5.0（API 21）

---

## 一、软件功能

### 1. 视频 → 实况照片（导出）

- 选本地视频，自由裁剪时长（时间轴拖动）
- **自定义封面帧**：播放头打点、按帧微调、或单独上传一张封面图
- 封面支持框选裁切、旋转 90°
- 画质（60%–100%）、封面分辨率（跟随视频 / 多档）可调
- **按手机品牌自动适配输出结构**，也支持手动指定
- 底部浮动「导出实况」，生成单文件 `.jpg` 直接落进相册

### 2. 实况照片拆解（新增）

- 「选实况」→ 从相册选一张实况照片 → 自动识别品牌与封装
- 按**原分辨率**拆出封面（字节级拷贝，不重压）与内嵌视频
- 两者分别写入相册 `DCIM/LivePhoto/`

### 3. 预览

- 点预览把「即将写入实况的那段视频」无损转封装后直接播放，所见即所得

### 4. 自动更新

- 每次启动检查 GitHub 仓库的 `version.json`（直连失败自动走镜像）
- 发现新版本弹窗询问，**用户同意后**才下载安装

### 5. 界面

- 「液态玻璃」风格：半透明玻璃卡片、渐变光斑背景、悬浮按钮

---

## 二、使用说明

### 安装

1. 到 [Releases](../../releases) 下载 `GalinaLiveWorkshop-vX.Y.apk`
2. 允许「安装未知应用」，安装即可
3. 首次打开建议授予「所有文件访问权限」（用于读取视频、写入相册）

### 做一张实况照片

1. 右上角「选视频」→ 相册里选一段视频
2. 下方时间轴：拖两侧把手裁剪区间，拖播放头或点按定位
3. 定位到想要的画面 → 点「打点 · 用此帧当封面」；或用「上传封面」选一张图
4. 在「输出参数」里确认画质/封面尺寸/时长
5. 点底部「导出实况」→ 完成后可在相册直接长按播放

### 拆解一张实况照片

1. 右上角「选实况」→ 选一张实况图
2. 进入「实况拆解」页，查看识别结果与分辨率
3. 点「拆解并保存到相册」
4. 到相册 `DCIM/LivePhoto/` 查看封面与视频

### 检查更新

- 启动时自动检查；也可以**长按底部「导出实况」**手动检查

---

## 三、实测支持的机型

### A. 真机实拍样本（逐字节对齐验证）

| 机型 | 系统 | 输出格式 | 拆解 |
| --- | --- | --- | --- |
| OPPO Find X10 Pro Max | ColorOS 17 | ✅ 适配 OPPO·一加·真我 | ✅ 含 HDR GainMap 前置项 |
| Redmi K80 | HyperOS | ✅ 适配 小米·Redmi·POCO | ✅ |
| Redmi Note12 Turbo | MIUI/HyperOS（旧版 MicroVideo） | ✅ | ✅ |
| vivo X200 Pro mini（3 张样本） | OriginOS | ✅ 适配 vivo·iQOO | ✅ |
| 三星 Galaxy S24 Ultra（HEIC 版） | One UI | ✅ | ✅ 通过 `mpvd` 盒 |
| iPhone18 Pro / Pro Max（微信「实况+原图」转封装） | iOS | 文件已转为 OPPO 容器 | ✅ |
| 华为阔直板（微信「实况+原图」转封装） | HarmonyOS | 文件已转为 OPPO 容器 | ✅ |

> 关于微信：安卓端微信发送「实况 + 原图」时，会把 iPhone/华为的实况**重新封装成 OPPO 的 OLive 容器**（XMP 里是 `MotionPhotoOwner="oplus"`）。这也说明「OPPO 格式」的兼容面特别广。

### B. 结构复刻验证（无真机样本，但字节布局与其原厂规范一致）

| 品牌 | 格式要点 | 导出 | 拆解 |
| --- | --- | --- | --- |
| 荣耀 / 华为（原生） | 尾部 60 字节 `LIVE_` 尾标，无 XMP | ✅（未真机测试） | ✅ |
| 三星 Galaxy（JPEG 版） | Google 风格 XMP + 92 字节 SEF 尾块 | ✅ | ✅ |
| 谷歌 Pixel | Google Motion Photo 1.0 | ✅ | ✅ |
| 索尼 Xperia | 官方声明遵循 Motion Photo 1.0 | ✅ | ✅ |
| 魅族 Flyme | 按 Google 标准尝试（未验证） | ⚠️ 未验证 | ⚠️ 未验证 |
| 一加 / realme / iQOO | 与 OPPO / vivo 同源 | ✅ | ✅ |

### C. 验证方法

- 导出：与四家原厂样本的 XMP / EXIF / MP4 布局逐字节比对
- 拆解：11 个真实样本 + 6 种格式往返（封装→拆解，视频长度误差为 0）
- 拆出的封面用 Pillow 解码校验尺寸；拆出的 MP4 通过 box 完整性校验（`ftyp`+`mdat`+`moov`，无尾部垃圾）

---

## 四、暂不支持的机型

| 机型/情况 | 原因 |
| --- | --- |
| **努比亚 / 红魔（nubia / Redmi 之外的 ZTE 系）** | 全网无公开格式证据，也没有真机样本，不做猜测性适配；导出时会提示「该品牌暂未适配」 |
| **iPhone 单文件 HEIC 实况** | iOS 的实况是「HEIC + 独立 MOV」两个文件，单文件 HEIC 里**结构上没有视频 item**（已解析其 174 个 item 证实），只能导出封面 |
| 华为 HarmonyOS NEXT 的 HEIC 动态照片 | 使用 HEIF 私有封装，暂未适配 |
| 未适配品牌 | 自动提示「该品牌暂未适配」，可手动选择最接近的格式尝试 |

---

## 五、技术要点（给开发者）

### 单文件实况封装对照

| 品牌 | 元数据 | 尾标 |
| --- | --- | --- |
| OPPO | 大端 EXIF `UserComment=Oplus_8388608` + XMP（GCamera + OpCamera） | 190 字节 OLive 尾块 |
| vivo | 大端 EXIF + XMP（VCamera） | 460 字节 `uuid` 盒（`cameralbum!`） |
| 小米（新版）/Google/索尼/魅族 | XMP Container（Primary + 视频两项） | 无 |
| 小米（旧版） | XMP `MicroVideoOffset` | 无 |
| 三星 | Google 风格 XMP | 92 字节 SEF 尾块 |
| 荣耀 / 华为 | **无 XMP** | 60 字节尾标：`v6_f{n}` / `{封面帧}:{总帧数}` / `LIVE_{MP4大小+20}` |

### 拆解定位算法

1. 解析 JPEG 段结构，正确跳过熵编码数据与 `FF00` 填充，定位主图 EOI
2. 依次尝试：Container 的 `Semantic="MotionPhoto"` 项长度 → `MicroVideoOffset` → 尾部 `LIVE_` → 扫描 `ftyp`
3. 视频起点 = 文件长度 − 视频项长度；用 box 遍历裁掉厂商尾标（支持 64 位 `largesize`）
4. HEIC：解析顶层 `mpvd` 盒取视频

### 转码

- 解码 → 编码器输入 Surface → H.264（MediaCodec），旋转写进 MP4 matrix
- 音轨用 AAC **交错写入**（先写完全部视频再补音频会导致静音）
- 转码失败自动回退为原封装

### 构建（不用 Gradle）

```powershell
# 需要 JDK 17、Android SDK build-tools 36、platform android-36
powershell -NoProfile -ExecutionPolicy Bypass -File build.ps1
# 产物：build\LivePhotoStudio-<版本>.apk
```

`build.ps1` 依次执行 `aapt2 compile / link` → `javac` → `d8` → `zipalign` → `apksigner`。

### 更新机制

仓库根目录的 `version.json`：

```json
{
  "versionCode": 22,
  "versionName": "3.1",
  "apkUrl": "https://github.com/Jadis038/galins-live-workshop/releases/download/v3.1/GalinaLiveWorkshop-v3.1.apk",
  "apkMirror": "https://ghproxy.net/https://github.com/...",
  "size": "710 KB",
  "changelog": "更新说明"
}
```

客户端按顺序尝试：jsDelivr → raw.githubusercontent → ghproxy / gh-proxy → GitHub Release API；APK 下载同样带镜像回退。

---

## 六、开源协议

本项目采用 **GNU General Public License v3.0（GPL-3.0）**，全文见 [LICENSE](LICENSE)。

选择它的理由：

- 实况照片格式是各家厂商逆向出来的经验成果，**不希望被人拿去闭源做成付费套壳**；
- GPL-3.0 要求分发修改版时同样开源，能保证后续改进回流社区；
- 如果你希望在**非商业闭源项目**里使用，或需要更宽松的条款（如 Apache-2.0 / MIT），可以联系作者**另行协商授权**——本项目在协议选择上是开放讨论的。

---

## 七、法律声明

1. **非官方工具**：本项目为个人开发的开源工具，与 OPPO、vivo、小米、三星、荣耀、华为、谷歌、苹果等厂商**没有任何隶属或合作关系**。文中出现的品牌名称与商标归各自权利人所有，仅用于说明兼容性。
2. **格式兼容性不代表授权**：本项目通过逆向分析公开样本实现格式兼容，不包含任何厂商的私有代码、SDK 或密钥。
3. **使用场景限制**：请仅将本工具用于**处理你拥有合法权利**的照片与视频。严禁用于伪造证据、侵犯他人肖像权/著作权、制作虚假信息或其他违法用途；由此产生的法律责任由使用者自行承担。
4. **免责**：本软件按「现状」提供，不附带任何明示或默示担保。作者不对因使用或无法使用本软件造成的任何直接或间接损失（包括但不限于照片损坏、数据丢失、设备异常）承担责任。**建议对重要原始素材保留备份**。
5. **相册兼容性**：各厂商相册的识别逻辑属于黑盒，系统升级后可能变化。若某机型无法播放，欢迎提交样本（Issue）协助改进。
6. **隐私**：本软件不上传、不收集任何照片、视频或个人信息；除「检查更新」外不进行任何网络请求。

---

## 八、致谢

- 软件图标：**Ho Wing Own**
- 测试支持：阿舍儿、对方正在输入…、猫沐恋风、无暇之人、野原新之助
- 封面随心挑，时长随心改；Галин 制作，永久免费

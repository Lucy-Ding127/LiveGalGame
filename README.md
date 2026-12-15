# LiveGalGame 优化版（Fork）

这是 [Live-GalGame/LiveGalGame](https://github.com/Live-GalGame/LiveGalGame) 的一个优化 Fork。原项目把现实对话做成 GalGame 界面：实时字幕、好感度、AI 回复选项。原作者欢迎自由开发和提交 PR，本 Fork 的改动已通过 [PR #62](https://github.com/Live-GalGame/LiveGalGame/pull/62) 提交回原仓库。

当前安卓优化版：**v1.8.9**，下载见 [Releases](https://github.com/Lucy-Ding127/LiveGalGame/releases)。

## 这个 Fork 改了什么

### 桌面端

- **修复 DeepSeek 等模型直接报错的问题**：原代码给所有 OpenAI 兼容端点无条件传 `reasoning_effort: "disabled"` 和 `thinking: { type: "disabled" }`，严格校验的服务商会整单返回 400。现在按服务商分别传参（DeepSeek/GLM 用 `thinking`，OpenAI 推理模型用 `reasoning_effort`，未知兼容端点不传额外参数）。建议生成、时机判断、复盘三处统一处理。
- **FunASR 模型下载自动重试**：四个模型各重试 3 次并退避等待，失败时报清是哪一步下载失败，不再把底层错误码原样抛给用户。
- **仓库整理**：根目录补上 `LICENSE` 让 GitHub 能识别 MIT 协议，README 链接更新为组织仓库。

### 安卓端

- **第三方 AI 接入**（原安卓端无 AI）：全屏「添加 AI 渠道」设置页，兼容协议可选 OpenAI / Anthropic / Responses；DeepSeek（默认）、智谱、OpenAI 预设，选完只填 API Key；Key 可粘贴、显示/隐藏；「获取模型」拉取列表点选或手动填。Key 只存本机，只发往用户配置的地址。
- **AI 常驻监听循环**：启动应用自动开启。除使用者自己的话外，只要听到内容就自动生成 3 个回复选项（带好感度变化预测）；使用者说完回答（无论是否采用选项）即关闭当前选项，继续听对方下一句；点选回复后说出口的那句会被忽略，不会误当对方的话。刚开机没听到真句子时不分析，避免 AI 编造无头选项。
- **相机流畅度**：默认实时预览（定时拍 CG 仍可切换），预览/拍照限 720p，PreviewView 用 SurfaceView 直出，拍照降采样解码，实时模式不再频繁刷新界面状态。
- **包体优化**：R8 代码压缩 + 资源收缩，补齐 Vosk/JNA 防混淆规则，安装包约 62MB（官方 v1.8.1 约 71MB）。
- **固定签名**：v1.8.7 起使用固定签名钥匙，后续版本可直接覆盖安装更新（v1.8.7 与更早测试包签名不同，首次需卸载旧版）。
- **新图标**：换成「赞」表情图。

## 下载测试包

见 [Releases](https://github.com/Lucy-Ding127/LiveGalGame/releases)。测试包说明：

- 包名加了 `.opt` 后缀，可以和官方版共存安装。
- v1.8.7 起签名固定，之后覆盖安装即可；从 v1.8.6 或更早升级需先卸载。
- 需要相机和麦克风权限（取景 + 离线语音识别字幕），AI 分析需要联网。

## 说明

- 安卓端：相机取景 + GalGame 界面 + Vosk 离线字幕 + 好感度系统 + 第三方 AI 回复分析（自备 API Key）。
- 桌面端为带 AI 的悬浮助手：双向实时字幕、回复建议、好感度预测、对话复盘，本地 FunASR 识别，LLM 需自备 API Key。
- 本 Fork 只做上述优化与 AI 接入，不改变原项目玩法和界面。

## 许可证

MIT，与原项目一致，版权归原作者所有。详见 [LICENSE](./LICENSE)。

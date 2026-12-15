# LiveGalGame 优化版（Fork）

这是 [Live-GalGame/LiveGalGame](https://github.com/Live-GalGame/LiveGalGame) 的一个优化 Fork。原项目把现实对话做成 GalGame 界面：实时字幕、好感度、AI 回复选项。原作者欢迎自由开发和提交 PR，本 Fork 的改动已通过 [PR #62](https://github.com/Live-GalGame/LiveGalGame/pull/62) 提交回原仓库。

## 这个 Fork 改了什么

### 桌面端

- **修复 DeepSeek 等模型直接报错的问题**：原代码给所有 OpenAI 兼容端点无条件传 `reasoning_effort: "disabled"` 和 `thinking: { type: "disabled" }`，严格校验的服务商会整单返回 400。现在按服务商分别传参（DeepSeek/GLM 用 `thinking`，OpenAI 推理模型用 `reasoning_effort`，未知兼容端点不传额外参数）。建议生成、时机判断、复盘三处统一处理。
- **FunASR 模型下载自动重试**：四个模型各重试 3 次并退避等待，失败时报清是哪一步下载失败，不再把底层错误码原样抛给用户。
- **仓库整理**：根目录补上 `LICENSE` 让 GitHub 能识别 MIT 协议，README 链接更新为组织仓库。

### 安卓端

- 开启 R8 代码压缩和资源收缩，补齐 Vosk/JNA 的防混淆保留规则（不加规则混淆后会崩）。
- Gradle 开启并行构建和构建缓存。
- 版本升至 1.8.2（versionCode 4）。
- 优化后安装包约 62MB，官方 v1.8.1 约 71MB。

## 下载测试包

见 [Releases](https://github.com/Lucy-Ding127/LiveGalGame/releases)。测试包说明：

- 包名加了 `.opt` 后缀，可以和官方版共存安装，不用先卸载。
- 使用测试签名，安装时系统提示未知来源属正常现象。
- 需要相机和麦克风权限（取景 + 离线语音识别字幕）。

## 说明

- 安卓端为离线整活应用：相机取景 + GalGame 界面 + Vosk 离线字幕 + 好感度系统，无 AI。
- 桌面端为带 AI 的悬浮助手：双向实时字幕、回复建议、好感度预测、对话复盘，本地 FunASR 识别，LLM 需自备 API Key。
- 本 Fork 只做上述优化，不改变原项目玩法和界面。

## 许可证

MIT，与原项目一致，版权归原作者所有。详见 [LICENSE](./LICENSE)。

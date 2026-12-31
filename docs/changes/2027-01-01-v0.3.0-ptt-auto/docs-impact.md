# 文档影响面 · LocalInterp v0.3.0

- 版本 0.3.0 / versionCode 5；APK `localinterp-0.3.0-{arm64-v8a,x86_64}.apk`；旧 0.2.2 移入 `dist/old-0.2.2/`。
- `Pipeline.Listener` 新增 `onPttState(holding,busy,lang)`；新增 `startPushToTalk/finishPushToTalk/stopPtt/isPttHolding/isPttBusy/getPttLang/runPttFileTest`。
- 行为变化：对话页从“点按开关自动会话”改为“每侧按住说话、松开翻译”，两侧方向由按下的按钮决定；同传页在低置信/空文本/脚本不符时尝试另一语种包；Segment 在播放前投递。
- 更新 README/CLAUDE/docs/{requirements,architecture,testing,ui-redesign,models,build,licenses}、dist 页面与截图、调研文档、项目记忆。

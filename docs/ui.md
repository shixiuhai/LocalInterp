# User interface

Version 0.5.0

## 1. Layout

The app has one portrait activity. From top to bottom:

1. Top bar with the screen title, a subtitle that changes by tab, and a settings button.
2. Global language-pair control: language A on the left, a swap button in the center, language B on the right. Tapping a language opens the language picker for that slot.
3. Content area for the selected mode.
4. Bottom navigation with three tabs: 同传, 对话, 文本.

The language pair is shared by all modes. Changing it while continuous mode is running stops the session, clears conversation state, updates model requirements, and rebuilds the tab content.

Screenshots of the main states are in [`docs/screenshots/`](screenshots/).

## 2. Continuous interpretation (同传)

Initial state: an empty-state message and a large circular microphone button at the bottom center, with a speech-output toggle to its left. A status line sits above the controls.

Running state:

- The microphone button turns into a stop control with a stop icon and a pulsing ring.
- A live card appears at the top of the transcript for the current utterance. It shows a direction badge, recognized source text, and a placeholder or completed translation.
- When the utterance completes, the card is replaced by a conversation bubble: source text on the left and translation on the right, with language labels.
- While a segment is being translated, synthesized or played, a 「取消本轮」 pill appears above the bottom controls. Tapping it stops the current turn; the listening session remains active.
- The speech-output toggle controls whether translated text is synthesized and played. Turning it off keeps text output.

State changes exposed through content descriptions: `开始同传`, `停止同传`, `取消本轮`.

## 3. Face-to-face conversation (面对面对话)

The screen is split into two equal rounded cards separated by a narrow control strip:

- Top card: the other person, using language B. The main text is rotated 180 degrees when the flip control is enabled so the phone can lie flat between two people.
- Bottom card: the user, using language A.

Each card contains a header with a side label and status dot, the main text area, a caption line, and a full-width hold button.

| State | Top/bottom card | Hold button |
|---|---|---|
| Idle | Both cards show their language and a placeholder | `按住说 <language>` on both sides |
| Recording | Only the pressed card is highlighted; the other card is dimmed and disabled | `松开结束 · 正在听…` |
| Slide-off cancel armed | Pressed card stays highlighted; hint changes | `松开取消` |
| Recognizing / translating / speaking | Initiating side shows busy state; the other side is available for a new turn | Initiating side changes to `取消本轮` |
| Finished | Source text stays on the speaker's side; translation appears on the other side | Returns to idle label |

Interaction rules:

- `ACTION_DOWN` on a side starts capture for that side's language. `ACTION_MOVE` more than 18 dp outside the button's bounds arms cancel. `ACTION_UP` finishes capture, or cancels if the slide-off state is armed.
- Only the pressed side can enter the active state; the opposite side is disabled while recording, so a single touch cannot activate both sides.
- Pressing the opposite side while a round is busy starts a new round and invalidates the previous one.
- The hint strip shows the current instruction, for example `按住说话 · 松开翻译`, `正在听… 松开结束 · 移出按钮取消`, `正在播报 · 点「取消本轮」可停止`, `已取消本轮`.
- The screen keeps the display on while this tab is visible.

The center control strip contains a flip button (`翻转上半屏`) that toggles the 180-degree rotation of the top card.

State changes exposed through content descriptions: `按住说 <language>`, `松开结束 · 正在听…`, `松开取消`, `取消本轮`, `翻转上半屏`.

## 4. Text (文本)

- Direction chips: `A → B` and `B → A` based on the current pair.
- Input card with a multiline text field.
- Two actions: `翻译并朗读` (primary) and `仅朗读` (secondary).
- Result card showing the translation, with a status line that includes direction and timing.
- Speech-only mode synthesizes the entered text in the source language without translating.

## 5. Settings and bottom sheets

Both the language picker and settings use a custom bottom sheet: rounded top corners, a drag handle, scrollable content, and rows with icon, label and optional value.

Settings rows:

| Row | Behavior |
|---|---|
| 语言 A | Opens the language picker for slot A |
| 语言 B | Opens the language picker for slot B |
| 交换 A ⇄ B | Swaps the pair |
| 语音播报 | Switch controlling synthesis and playback |
| 语音打断播报（AEC+VAD） | Switch controlling barge-in; requires device AEC |
| 调试：WAV 文件测试 | Opens the debug dialog |
| 关于本地同传 | Shows the version, languages, model licenses and runtime chain |

### Language picker

Lists all nine languages in a fixed order: 中文, English, Oʻzbekcha, Русский, Українська, 日本語, Español, Français, Deutsch. The current selection for the target slot is marked with a check icon. Selecting a language updates both the top control and whichever tab is visible.

### Debug WAV dialog

The dialog is scrollable and contains:

- Two bundled samples: 内置示例中文 and 内置示例English.
- A system file picker button (`选择手机WAV`) using `ACTION_OPEN_DOCUMENT`; the selected file is copied into the app's external files directory.
- A list of WAV files already present in that directory.
- A path field, a `运行文件测试` button and a result area.
- Validation messages in the result area when the path is empty, missing, or unreadable, instead of a transient toast alone.

A file test runs the same pipeline as continuous mode without a microphone and writes `file_test.log` plus an output WAV file. The result area shows a summary including segment count and language directions.

## 6. Visual system

The UI is built from code (`ui/Ui.java`) and uses the system light or dark mode.

| Token | Light | Dark | Use |
|---|---|---|---|
| `BG` | `#F4F6F8` | `#0B0F14` | Screen background |
| `SURFACE` | `#FFFFFF` | `#141A22` | Cards and sheets |
| `SURFACE_2` | `#EEF1F5` | `#1E2733` | Secondary controls and bubbles |
| `TEXT` | `#101828` | `#F2F5F8` | Primary text |
| `MUTED` | `#667085` | `#8B98A9` | Secondary text and captions |
| `ACCENT` | `#0F766E` | `#2DD4BF` | Primary actions and active state |
| `ACCENT_SOFT` | `#E0F2F0` | `#0E3B38` | Selected chips |
| `DANGER` | `#D92D20` | `#F87171` | Cancel and stop states |
| `DANGER_SOFT` | `#FEE4E2` | `#3A1717` | Destructive soft background |
| `BORDER` | `#E4E7EC` | `#243041` | Card outlines |

Shapes: cards and sheets use 22 dp corner radii with a thin border; buttons use 16 dp; chips and circular controls use fully rounded corners. Icons are vector drawables, tinted per state. Touchable controls use ripple feedback. Typography uses the system sans-serif family with medium weight for headings and buttons.

## 7. Accessibility and test identifiers

Every actionable control has a `contentDescription` so it can be found by TalkBack and by the uiautomator test suite:

| Control | Description |
|---|---|
| Settings button | `设置` |
| Swap button | `交换语言` |
| Language A / B control | `语言 A：<name>` / `语言 B：<name>` |
| Bottom tabs | `同传`, `对话`, `文本` |
| Microphone button | `开始同传` / `停止同传` |
| Speech output | `语音播报` |
| Listen cancel pill | `取消本轮` |
| Conversation hold button | `按住说 <language>`, `松开结束 · 正在听…`, `松开取消`, `取消本轮` |
| Flip top half | `翻转上半屏` |
| Text actions | `翻译并朗读`, `仅朗读` |
| Debug WAV controls | `内置示例中文`, `内置示例English`, `选择手机WAV`, `运行文件测试`, `选用 <filename>` |

The listen microphone button uses a frame layout with a 76 dp visual circle so the pulse ring can animate outside the button without affecting layout size. System animation scale changes do not affect functional state because all state changes are driven by pipeline callbacks rather than animation completion.

## 8. Keyboard and back behavior

The activity is single-top and portrait-only. Text input uses the system keyboard. Dismissing a bottom sheet or dialog returns to the same tab and preserves the current language pair and switches. Leaving the app stops or backgrounds the service according to Android foreground service rules.

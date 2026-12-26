---
name: notes-sync
description: 把对话内容、总结或指定文本与图片推送到 Jim 的本地笔记库，并自动附带身份信息。用户说"推送到我的笔记""同步到笔记""存进笔记""记录到笔记""发到笔记""把这些内容存下来"时使用。支持一次推送多条文本和多张图片。
agent_created: true
---

# 推送内容到笔记

把当前对话中用户指定的内容（或用户明确要求总结后的结论）连同图片一起写入本地 Markdown 笔记库，自动记录作者、来源 Agent、时间、标签与内容哈希。

## 执行方式

在技能根目录下调用脚本（若当前工作目录不是技能根目录，使用绝对路径）：

```bash
python scripts/submit.py --text "正文内容" --title "标题" --tags "标签1,标签2"
```

常用参数：

| 参数 | 说明 |
|---|---|
| `--text` | 直接传正文 |
| `--text-file` | 从文件读取正文（长文本用这个） |
| `--stdin` | 从标准输入读取正文 |
| `--title` | 笔记标题，不传则取正文首行 |
| `--tags` | 逗号分隔标签 |
| `--image` | 图片路径，可重复传多次 |
| `--agent` | 来源 Agent 名称，默认取 `config.json` 的 `default_agent` |
| `--author` | 作者身份，默认取 `config.json` 的 `owner` |
| `--session` | 会话 ID，可选 |
| `--config` | 指定配置文件路径（默认同目录 `config.json`） |

`--text` / `--text-file` / `--stdin` 三选一；允许只有图片没有文字。

## 身份信息

`config.json` 保存默认身份与笔记库位置：

```json
{
  "owner": "Jim",
  "default_agent": "WorkBuddy",
  "notes_dir": "E:/1-work/notes"
}
```

- 来源 Agent 明确知道自己是谁时（如 Claude Code、Codex CLI），显式传 `--agent`，否则用默认值
- 用户指定署名时传 `--author`
- 能拿到会话 ID 时传 `--session`
- 以上信息写入每篇笔记的 YAML frontmatter，便于日后追溯

## 内容处理规则

1. 用户说「把这些内容推送到笔记」时，保留用户指定的原文，不要擅自改写；只有明确要求「总结后推送」才先提炼
2. 图片：
   - 用户给出本地图片路径时，直接 `--image <路径>` 逐个传入
   - 对话中以附件/生成结果出现的图片，先落盘为临时文件再传 `--image`
   - 图片按内容哈希去重存入当日 `assets/`，笔记中用相对链接引用
3. 重复推送相同内容不会生成第二份笔记，脚本返回 `duplicate` 和已有路径

## 输出

脚本输出一行 JSON：`status` 为 `created` 或 `duplicate`，`path` 为保存路径，`images` 为图片数量。向用户简要回报保存位置与图片数即可，不要复述全文。

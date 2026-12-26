#!/usr/bin/env python3
"""把 Agent 总结的文本与图片推送到本地笔记库。

用法示例:
  python submit.py --text "结论内容" --title "标题" --tags "架构,同步"
  python submit.py --text-file summary.md --image shot.png --agent "Claude Code"
  python submit.py --stdin --image a.png --image b.jpg
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import sys
import tempfile
from datetime import datetime, timedelta
from pathlib import Path

IMAGE_EXTS = {".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp", ".svg"}
SKILL_DIR = Path(__file__).resolve().parent.parent


def load_config(path):
    cfg_path = Path(path) if path else Path(
        os.environ.get("NOTES_SYNC_CONFIG") or (SKILL_DIR / "config.json")
    )
    if not cfg_path.is_file():
        raise SystemExit(f"配置文件不存在: {cfg_path}")
    cfg = json.loads(cfg_path.read_text(encoding="utf-8"))
    return cfg, cfg_path


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def yaml_scalar(value):
    """JSON 字符串是合法的 YAML 双引号标量，避免冒号/引号破坏 frontmatter。"""
    return json.dumps(str(value), ensure_ascii=False)


def slugify(text, maxlen=44):
    text = re.sub(r'[\\/:*?"<>|\r\n\t]+', "-", text.strip())
    text = re.sub(r"\s+", "-", text)
    return text[:maxlen].strip("-") or "note"


def write_atomic(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=path.parent, prefix=".tmp-", suffix=".md")
    try:
        with os.fdopen(fd, "w", encoding="utf-8", newline="\n") as f:
            f.write(content)
        os.replace(tmp, path)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


def collect_images(paths, assets_dir, stamp):
    assets_dir.mkdir(parents=True, exist_ok=True)
    results = []
    for raw in paths:
        src = Path(raw).expanduser()
        if not src.is_file():
            raise SystemExit(f"图片文件不存在: {src}")
        data = src.read_bytes()
        digest = sha256_bytes(data)
        ext = src.suffix.lower()
        if ext not in IMAGE_EXTS:
            raise SystemExit(f"不支持的图片格式: {src.suffix} ({src})")
        name = f"{stamp}_{digest[:8]}{ext}"
        dst = assets_dir / name
        if not dst.exists():
            shutil.copy2(src, dst)
        results.append({"name": name, "hash": digest, "original": src.name})
    return results


def find_existing(notes_dir, content_hash, days=31):
    today = datetime.now().date()
    for offset in range(days):
        day_dir = notes_dir / (today - timedelta(days=offset)).strftime("%Y-%m-%d")
        if not day_dir.is_dir():
            continue
        for md in day_dir.glob("*.md"):
            try:
                head = md.read_text(encoding="utf-8").split("---", 2)
                if len(head) < 3:
                    continue
                m = re.search(r'^content_hash:\s*"([0-9a-f]{64})"\s*$', head[1], re.M)
                if m and m.group(1) == content_hash:
                    return md
            except OSError:
                continue
    return None


def main():
    parser = argparse.ArgumentParser(description="推送文本与图片到本地笔记库")
    parser.add_argument("--text", help="正文内容")
    parser.add_argument("--text-file", help="从文件读取正文")
    parser.add_argument("--stdin", action="store_true", help="从标准输入读取正文")
    parser.add_argument("--title", help="笔记标题")
    parser.add_argument("--tags", help="逗号分隔的标签")
    parser.add_argument("--image", action="append", default=[], help="图片路径，可重复")
    parser.add_argument("--agent", help="来源 Agent 名称")
    parser.add_argument("--author", help="作者身份，默认取 config.owner")
    parser.add_argument("--session", help="会话 ID，可选")
    parser.add_argument("--config", help="配置文件路径")
    parser.add_argument("--notes-dir", help="覆盖笔记库根目录")
    args = parser.parse_args()

    cfg, cfg_path = load_config(args.config)
    notes_dir = Path(args.notes_dir or cfg["notes_dir"]).expanduser()
    owner = args.author or cfg.get("owner", "")
    agent = args.agent or cfg.get("default_agent", "unknown")

    sources = [args.text, args.text_file, "--stdin" if args.stdin else None]
    if sum(1 for s in sources if s) > 1:
        raise SystemExit("--text / --text-file / --stdin 只能选一个")

    if args.stdin:
        body = sys.stdin.read()
    elif args.text_file:
        body = Path(args.text_file).expanduser().read_text(encoding="utf-8")
    else:
        body = args.text or ""

    body = body.strip()
    if not body and not args.image:
        raise SystemExit("没有可推送的内容：至少提供 --text 或 --image")

    now = datetime.now().astimezone()
    date_str = now.strftime("%Y-%m-%d")
    time_str = now.strftime("%H%M%S")
    stamp = now.strftime("%Y%m%d_%H%M%S")
    day_dir = notes_dir / date_str
    assets_dir = day_dir / "assets"

    images = collect_images(args.image, assets_dir, stamp)
    content_hash = sha256_bytes(
        (body + "\n" + "\n".join(i["hash"] for i in images)).encode("utf-8")
    )

    existing = find_existing(notes_dir, content_hash)
    if existing:
        print(json.dumps({"status": "duplicate", "path": str(existing)}, ensure_ascii=False))
        return

    title = (args.title or "").strip()
    if not title:
        first_line = next((ln.strip().lstrip("# ").strip() for ln in body.splitlines() if ln.strip()), "")
        title = first_line[:60] or "未命名笔记"

    tags = [t.strip() for t in (args.tags or "").split(",") if t.strip()]
    note_id = f"{date_str}-{time_str}-{slugify(agent, 20)}-{content_hash[:6]}"
    filename = f"{time_str}-{slugify(agent, 20)}-{content_hash[:6]}.md"
    target = day_dir / filename

    lines = [
        "---",
        f"id: {yaml_scalar(note_id)}",
        f"author: {yaml_scalar(owner)}",
        f"source_agent: {yaml_scalar(agent)}",
    ]
    if args.session:
        lines.append(f"session_id: {yaml_scalar(args.session)}")
    lines += [
        f"created_at: {yaml_scalar(now.isoformat(timespec='seconds'))}",
        f"status: {yaml_scalar('inbox')}",
        f"content_hash: {yaml_scalar(content_hash)}",
        f"tags: {json.dumps(tags, ensure_ascii=False)}",
        "---",
        "",
        f"# {title}",
        "",
    ]
    if body:
        lines += [body, ""]
    if images:
        lines += ["## 图片", ""]
        for idx, img in enumerate(images, 1):
            lines.append(f"![图片 {idx}](assets/{img['name']})")
        lines.append("")

    write_atomic(target, "\n".join(lines))
    print(
        json.dumps(
            {
                "status": "created",
                "path": str(target),
                "id": note_id,
                "title": title,
                "images": len(images),
                "config": str(cfg_path),
            },
            ensure_ascii=False,
        )
    )


if __name__ == "__main__":
    main()

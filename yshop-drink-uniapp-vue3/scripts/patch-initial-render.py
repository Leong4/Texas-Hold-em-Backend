#!/usr/bin/env python3
"""构建后补丁：向 dist 每个页面 json 注入 initialRenderingCache=static。

背景：uni-app vue3 编译器会丢弃 pages.json style 里的 initialRenderingCache（原生字段白名单外）。
该字段让微信缓存页面首次渲染，消除转场白闪（2026-11-10 店主反馈榜单返回白屏）。
用法：python3 patch-initial-render.py <dist-dir>
"""
import json
import sys
from pathlib import Path

dist = Path(sys.argv[1]).resolve()
count = 0
for page_json in sorted(dist.rglob('*.json')):
    rel = page_json.relative_to(dist).as_posix()
    if rel == 'app.json' or '/' not in rel:
        # 跳过 app.json 与根级配置；仅处理页面级 json（与同名 .wxml 成对）
        continue
    if not (page_json.parent / (page_json.stem + '.wxml')).exists():
        continue
    data = json.loads(page_json.read_text(encoding='utf-8'))
    if isinstance(data, dict) and 'initialRenderingCache' not in data:
        data['initialRenderingCache'] = 'static'
        page_json.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding='utf-8')
        count += 1
print(f'patched {count} page json files')

#!/usr/bin/env python3
"""Aggregates summary.json outputs from all parallel AWG CI matrix jobs into one report."""

import argparse
import json
import os
import sys
from pathlib import Path
from typing import Any, Dict, List


def short_tiles(raw: str) -> str:
    prefix = "[AWG Bridge] Modded tiles placed by mod:"
    if prefix in raw:
        return raw.split(prefix, 1)[1].strip()
    return raw.strip() or "none"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--input-dir", required=True)
    parser.add_argument("--out-md", required=True)
    args = parser.parse_args()

    root = Path(args.input_dir)
    json_files = sorted(root.rglob("summary.json"))
    results: List[Dict[str, Any]] = []
    for jf in json_files:
        try:
            results.append(json.loads(jf.read_text(encoding="utf-8")))
        except Exception as ex:
            results.append({
                "case_name": jf.parent.name,
                "world_size": "?",
                "dimensions": "?",
                "passed": False,
                "mod_count": 0,
                "stage2_sec": 0.0,
                "stage3_sec": 0.0,
                "wld_mb": 0.0,
                "twld_kb": 0,
                "modded_tiles": "",
                "netcompat_redirects": [],
                "failures": [f"Could not parse {jf}: {ex}"],
            })

    total = len(results)
    passed_count = sum(1 for r in results if r.get("passed"))
    failed_count = total - passed_count
    overall = "ALL PASSED" if (total > 0 and failed_count == 0) else "FAILURES DETECTED"

    lines = [
        f"# Parallel AWG + Mod WorldGen Report — {overall} ({passed_count}/{total})",
        "",
        "| Suite | Size | Mods | Status | Stage 2 | Stage 3 | World (`.wld`/`.twld`) | Modded Tiles Placed |",
        "| --- | --- | ---: | --- | ---: | ---: | --- | --- |",
    ]
    for r in results:
        status = "PASS" if r.get("passed") else "FAIL"
        s3 = f"{r.get('stage3_sec', 0)}s" if r.get("stage3_tested") else "skip"
        world_str = f"{r.get('wld_mb', 0):.2f} MB / {r.get('twld_kb', 0)} KB"
        tiles = short_tiles(r.get("modded_tiles", ""))
        lines.append(
            f"| `{r.get('case_name')}` | `{r.get('world_size')}` ({r.get('dimensions')}) | {r.get('mod_count', 0)} | "
            f"**{status}** | {r.get('stage2_sec', 0)}s | {s3} | {world_str} | `{tiles}` |"
        )

    lines += ["", "## Per-Suite Diagnostics"]
    for r in results:
        status = "PASSED" if r.get("passed") else "FAILED"
        lines.append(f"### `{r.get('case_name')}` ({status})")
        if r.get("genvars"):
            lines.append(f"- **GenVars:** `{r['genvars']}`")
        if r.get("chests"):
            lines.append(f"- **Chests:** `{r['chests']}`")
        if r.get("netcompat_redirects"):
            lines.append(f"- **NetCompat Redirects ({len(r['netcompat_redirects'])}):**")
            for nc in r["netcompat_redirects"]:
                lines.append(f"  - `{nc}`")
        if r.get("isolated_warnings"):
            lines.append(f"- **Isolated Pass Warnings ({len(r['isolated_warnings'])}):**")
            for w in r["isolated_warnings"]:
                lines.append(f"  - `{w}`")
        if r.get("failures"):
            lines.append("- **Failures:**")
            for f in r["failures"]:
                lines.append(f"  - {f}")
        lines.append("")

    md_text = "\n".join(lines) + "\n"
    Path(args.out_md).write_text(md_text, encoding="utf-8")
    step_summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if step_summary:
        with open(step_summary, "a", encoding="utf-8") as fp:
            fp.write(md_text)

    print(md_text, flush=True)
    return 0 if (total > 0 and failed_count == 0) else 1


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
"""Aggregates summary.json outputs from all parallel AWG CI matrix jobs into one dashboard."""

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
                "awg_overrides": "",
                "passed": False,
                "mod_count": 0,
                "s2_finalized_mods": 0,
                "s2_expected_mods": 0,
                "s3_finalized_mods": 0,
                "s3_expected_mods": 0,
                "s2_loaded_100": False,
                "s3_loaded_100": False,
                "stage2_sec": 0.0,
                "stage3_sec": 0.0,
                "wld_mb": 0.0,
                "twld_kb": 0,
                "chest_valid": 0,
                "chest_pruned": 0,
                "map_audit": {"ok": False, "error": "unparseable summary"},
                "modded_tiles": "",
                "netcompat_redirects": [],
                "failures": [f"Could not parse {jf}: {ex}"],
            })

    results.sort(key=lambda r: str(r.get("case_name", "")))

    total = len(results)
    passed_count = sum(1 for r in results if r.get("passed"))
    failed_count = total - passed_count
    overall = "ALL PASSED" if (total > 0 and failed_count == 0) else "FAILURES DETECTED"

    lines = [
        f"# 10-Way Parallel AWG + Mod WorldGen Report — {overall} ({passed_count}/{total})",
        "",
        "| Suite | Size / Layout | Status | Loaded (S2/S3) | World (`.wld`/`.twld`) | Chests | Map Audit | Modded Tiles Placed |",
        "| --- | --- | --- | --- | --- | --- | --- | --- |",
    ]
    for r in results:
        status = "PASS" if r.get("passed") else "FAIL"
        world_str = f"{r.get('wld_mb', 0):.2f} MB / {r.get('twld_kb', 0)} KB"
        tiles = short_tiles(r.get("modded_tiles", ""))
        ovr = f" · `{r['awg_overrides']}`" if r.get("awg_overrides") else ""
        s2_m = f"{r.get('s2_finalized_mods', 0)}/{r.get('s2_expected_mods', 0)}"
        s3_m = f"{r.get('s3_finalized_mods', 0)}/{r.get('s3_expected_mods', 0)}" if r.get("stage3_tested") else "skip"
        s2_ok = "100%" if r.get("s2_loaded_100") else "ERR"
        s3_ok = ("100%" if r.get("s3_loaded_100") else "ERR") if r.get("stage3_tested") else "skip"
        chests = f"{r.get('chest_valid', 0)} ({r.get('chest_pruned', 0)} pruned)"
        ma = r.get("map_audit") or {}
        map_str = f"OK ({ma.get('underground_solid_pct', '?')}% UG)" if ma.get("ok") else "FAIL"
        lines.append(
            f"| `{r.get('case_name')}` | `{r.get('world_size')}` ({r.get('dimensions')}){ovr} | "
            f"**{status}** | `{s2_m}` ({s2_ok}) / `{s3_m}` ({s3_ok}) | {world_str} | {chests} | {map_str} | `{tiles}` |"
        )

    lines += ["", "## Per-Suite Diagnostics"]
    for r in results:
        status = "PASSED" if r.get("passed") else "FAILED"
        lines.append(f"### `{r.get('case_name')}` ({status})")
        if r.get("genvars"):
            lines.append(f"- **GenVars:** `{r['genvars']}`")
        if r.get("chests"):
            lines.append(f"- **Chests:** `{r['chests']}`")
        if r.get("tile_entities"):
            lines.append(f"- **Tile Entities:** `{r['tile_entities']}`")
        if r.get("netcompat_redirects"):
            lines.append(f"- **NetCompat Redirects ({len(r['netcompat_redirects'])}):**")
            for nc in r["netcompat_redirects"]:
                lines.append(f"  - `{nc}`")
        if r.get("canplace_relaxations"):
            lines.append(f"- **CanPlace Anti-Hang Relaxations ({len(r['canplace_relaxations'])}):**")
            for cr in r["canplace_relaxations"]:
                lines.append(f"  - `{cr}`")
        if r.get("isolated_warnings"):
            lines.append(f"- **Isolated Pass Failures ({len(r['isolated_warnings'])}):**")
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

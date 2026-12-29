#!/usr/bin/env python3
"""
End-to-end GitHub Actions emulator for tML-Pocket-Hoster's Terra AWG + Mod WorldGen pipeline.

Runs the exact same 3-stage pipeline as Android/Desktop on ubuntu-latest without building an APK:
  Stage 1: Terra AWG v1.6.1 generates a custom base .wld + base map PNG
  Stage 2: Headless tModLoader.dll -server with PocketHosterAwgBridge.tmod + PocketHoster.NetCompat.dll
           (+ PocketHoster.Net10Runtime.dll) + optional hide_android.so injects selected mods'
           GenPasses & PostWorldGen(), settles liquids, and renders modded-preview.png
  Stage 3: Strips PocketHosterAwgBridge.tmod and boots the generated .wld + .twld as a normal
           dedicated server to verify clean world load, SubworldLibrary, and zero crash/reload loops.

Outputs both `summary.md` and structured `summary.json` so parallel matrix runs can be
aggregated into a single combined report.
"""

import argparse
import json
import os
import re
import shutil
import struct
import subprocess
import sys
import threading
import time
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple


PRESETS: Dict[str, List[str]] = {
    "net10-compat": [
        "2760520795",  # Particle Library (v3.3+ targets .NET 10 + log4net 3.3)
        "2909886416",  # Thorium Mod
    ],
    "medium-stars-starlight": [
        "2790924965",  # Structure Helper (required by Starlight River)
        "2785100219",  # Subworld Library (required by The Stars Above)
        "2909886416",  # Thorium Mod
        "2563862309",  # The Stars Above
        "2984622072",  # Starlight River
    ],
    "heavy-calamity": [
        "2824688072",  # Calamity Mod
        "2824688266",  # Calamity Mod Music
        "2909886416",  # Thorium Mod
        "2570931073",  # Fargo's Mutant Mod
        "3478363753",  # DAYBREAK
        "2815540735",  # Fargo's Souls Mod
        "3044249615",  # Calamity - Fargo's Souls DLC
        "3222493606",  # Luminance
        "2785100219",  # Subworld Library
        "2995193002",  # Calamity: Wrath of the Gods
        "2563862309",  # The Stars Above
        "2790924965",  # Structure Helper
        "3703340292",  # Split
    ],
    "heavy-non-calamity": [
        "2790924965",  # Structure Helper
        "2785100219",  # Subworld Library
        "2909886416",  # Thorium Mod
        "2984622072",  # Starlight River
        "2833852432",  # Spooky Mod
        "2563862309",  # The Stars Above
        "3703340292",  # Split
    ],
}

# (width, height, autocreate_code, stage2_timeout_sec, stage3_timeout_sec)
WORLD_SIZES: Dict[str, Tuple[int, int, int, int, int]] = {
    "small": (4200, 1200, 1, 420, 240),
    "medium": (6400, 1800, 2, 540, 300),
    "large": (8400, 2400, 3, 720, 360),
}


def read_7bit_int(fp) -> int:
    value = 0
    shift = 0
    while True:
        b = fp.read(1)
        if not b:
            raise EOFError("Unexpected EOF reading 7-bit int")
        byte = b[0]
        value |= (byte & 0x7F) << shift
        if (byte & 0x80) == 0:
            return value
        shift += 7
        if shift > 35:
            raise ValueError("Invalid 7-bit encoded int")


def read_dotnet_string(fp) -> str:
    length = read_7bit_int(fp)
    data = fp.read(length)
    if len(data) != length:
        raise EOFError("Unexpected EOF reading .NET string")
    return data.decode("utf-8", errors="replace")


def read_tmod_header(path: Path) -> Tuple[str, str, str]:
    """Reads (internal_name, mod_version, tml_loader_version) from a .tmod binary header."""
    with path.open("rb") as fp:
        magic = fp.read(4)
        if magic != b"TMOD":
            raise ValueError(f"{path.name}: invalid TMOD magic {magic!r}")
        loader_ver = read_dotnet_string(fp)
        fp.seek(20 + 256, os.SEEK_CUR)  # 20-byte SHA1 + 256-byte RSA signature
        _content_len = struct.unpack("<i", fp.read(4))[0]
        mod_name = read_dotnet_string(fp)
        mod_ver = read_dotnet_string(fp)
        return mod_name, mod_ver, loader_ver


def version_tuple_from_path(path: Path) -> Tuple[int, ...]:
    best: Tuple[int, ...] = ()
    for part in path.parts[:-1]:
        seg = part.lstrip("vV")
        nums = seg.split(".")
        if len(nums) >= 2 and all(n.isdigit() for n in nums):
            tup = tuple(int(n) for n in nums)
            if tup > best:
                best = tup
    return best


def pick_best_tmod(item_dir: Path) -> Optional[Path]:
    tmods = sorted(p for p in item_dir.rglob("*.tmod") if p.is_file())
    if not tmods:
        return None
    if len(tmods) == 1:
        return tmods[0]
    tmods.sort(
        key=lambda p: (version_tuple_from_path(p), p.stat().st_size),
        reverse=True,
    )
    return tmods[0]


def download_workshop_mods(
    workshop_ids: List[str],
    steamcmd_bin: Path,
    cache_dir: Path,
    mods_dir: Path,
) -> List[Dict[str, str]]:
    mods_dir.mkdir(parents=True, exist_ok=True)
    cache_dir.mkdir(parents=True, exist_ok=True)

    deduped_ids: List[str] = []
    seen_ids = set()
    for wid in workshop_ids:
        w = wid.strip()
        if w and w not in seen_ids:
            seen_ids.add(w)
            deduped_ids.append(w)

    missing_ids = []
    for wid in deduped_ids:
        item_dir = cache_dir / "steamapps" / "workshop" / "content" / "1281930" / wid
        if not item_dir.is_dir() or not list(item_dir.rglob("*.tmod")):
            missing_ids.append(wid)

    if missing_ids:
        print(f"[Harness] Downloading {len(missing_ids)} Workshop mod(s) via steamcmd: {', '.join(missing_ids)}", flush=True)
        for attempt in range(1, 4):
            cmd = [str(steamcmd_bin), "+force_install_dir", str(cache_dir), "+login", "anonymous"]
            for wid in missing_ids:
                cmd += ["+workshop_download_item", "1281930", wid]
            cmd += ["+quit"]
            proc = subprocess.run(cmd, check=False)
            still_missing = [
                wid for wid in missing_ids
                if not (cache_dir / "steamapps" / "workshop" / "content" / "1281930" / wid).is_dir()
                or not list((cache_dir / "steamapps" / "workshop" / "content" / "1281930" / wid).rglob("*.tmod"))
            ]
            if not still_missing:
                break
            print(f"[Harness] steamcmd attempt {attempt} (rc={proc.returncode}) still missing: {still_missing}", flush=True)
            missing_ids = still_missing
            time.sleep(4)

    installed: List[Dict[str, str]] = []
    seen_names = set()
    for wid in deduped_ids:
        item_dir = cache_dir / "steamapps" / "workshop" / "content" / "1281930" / wid
        best = pick_best_tmod(item_dir) if item_dir.is_dir() else None
        if best is None:
            raise RuntimeError(f"Failed to download a .tmod for Steam Workshop ID {wid}")
        mod_name, mod_ver, loader_ver = read_tmod_header(best)
        dest = mods_dir / f"{mod_name}.tmod"
        shutil.copy2(best, dest)
        if mod_name.lower() not in seen_names:
            seen_names.add(mod_name.lower())
            installed.append({
                "workshop_id": wid,
                "name": mod_name,
                "version": mod_ver,
                "loader_version": loader_ver,
                "source_rel": str(best.relative_to(item_dir)),
                "size_kb": str(dest.stat().st_size // 1024),
            })
            print(
                f"[Harness] Installed {mod_name} v{mod_ver} (tML {loader_ver}, {dest.stat().st_size // 1024} KB) "
                f"from Workshop {wid} ({best.relative_to(item_dir)})",
                flush=True,
            )
    return installed


def update_ini_key(text: str, key: str, value: str) -> str:
    pattern = re.compile(rf"(?im)^\s*{re.escape(key)}\s*=.*$")
    line = f"{key} = {value}"
    if pattern.search(text):
        return pattern.sub(line, text, count=1)
    sep = "" if (not text or text.endswith("\n")) else "\n"
    return f"{text}{sep}{line}\n"


def run_stage1_terra_awg(
    terra_awg_dir: Path,
    stage_dir: Path,
    width: int,
    height: int,
    world_name: str,
    log_path: Path,
) -> Tuple[Path, Optional[Path], float]:
    stage_dir.mkdir(parents=True, exist_ok=True)
    exe_candidates = [
        terra_awg_dir / "terra-awg",
        terra_awg_dir / "build" / "terra-awg",
    ]
    exe = next((p for p in exe_candidates if p.is_file()), None)
    if exe is None:
        exe = next((p for p in terra_awg_dir.rglob("terra-awg") if p.is_file() and os.access(p, os.X_OK)), None)
    if exe is None:
        raise FileNotFoundError(f"terra-awg binary not found under {terra_awg_dir}")

    default_ini = next((p for p in [terra_awg_dir / "terra-awg.ini", exe.parent / "terra-awg.ini"] if p.is_file()), None)
    ini_text = default_ini.read_text(encoding="utf-8", errors="replace") if default_ini else ""
    ini_text = update_ini_key(ini_text, "name", world_name)
    ini_text = update_ini_key(ini_text, "width", str(width))
    ini_text = update_ini_key(ini_text, "height", str(height))
    ini_text = update_ini_key(ini_text, "mode", "classic")
    ini_text = update_ini_key(ini_text, "seed", "RANDOM")
    ini_text = update_ini_key(ini_text, "map", "true")
    (stage_dir / "terra-awg.ini").write_text(ini_text, encoding="utf-8")

    print(f"[Harness] Stage 1: Running {exe} ({width}x{height})...", flush=True)
    t0 = time.monotonic()
    with log_path.open("w", encoding="utf-8") as log_fp:
        proc = subprocess.Popen(
            [str(exe)],
            cwd=str(stage_dir),
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            errors="replace",
        )
        assert proc.stdout is not None
        for raw in proc.stdout:
            log_fp.write(raw)
            sys.stdout.write(f"[AWG] {raw}")
            sys.stdout.flush()
        rc = proc.wait(timeout=240)
    elapsed = time.monotonic() - t0
    if rc != 0:
        raise RuntimeError(f"Stage 1 terra-awg failed with exit code {rc}")

    wlds = sorted(stage_dir.glob("*.wld"), key=lambda p: p.stat().st_mtime, reverse=True)
    if not wlds:
        raise RuntimeError(f"Stage 1 terra-awg did not produce a .wld file in {stage_dir}")
    pngs = sorted(stage_dir.glob("*.png"), key=lambda p: p.stat().st_mtime, reverse=True)
    base_png = pngs[0] if pngs else None
    print(
        f"[Harness] Stage 1 complete in {elapsed:.1f}s: {wlds[0].name} ({wlds[0].stat().st_size / 1048576:.2f} MB)"
        + (f" + {base_png.name}" if base_png else ""),
        flush=True,
    )
    return wlds[0], base_png, elapsed


def is_server_ready(line: str) -> bool:
    low = line.lower()
    return (
        "listening on port" in low
        or "server started" in low
        or "type 'help' for a list of commands" in low
    )


def run_tml_server(
    label: str,
    tml_dir: Path,
    save_dir: Path,
    config_path: Path,
    extra_env: Dict[str, str],
    log_path: Path,
    timeout_sec: int = 480,
    abort_on_bridge_disable: bool = False,
) -> Tuple[int, List[str], Optional[str]]:
    dotnet_bin = shutil.which("dotnet") or "dotnet"
    cmd = [
        dotnet_bin,
        str(tml_dir / "tModLoader.dll"),
        "-server",
        "-nosteam",
        "-config",
        str(config_path),
        "-tmlsavedirectory",
        str(save_dir),
    ]
    env = os.environ.copy()
    env.update(extra_env)

    print(f"[Harness] {label}: launching headless tModLoader...", flush=True)
    lines: List[str] = []
    fatal_reason: Optional[str] = None
    exit_sent = threading.Event()

    proc = subprocess.Popen(
        cmd,
        cwd=str(tml_dir),
        env=env,
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        errors="replace",
        bufsize=1,
    )

    def send_exit_once() -> None:
        if exit_sent.is_set():
            return
        exit_sent.set()
        print(f"[Harness] {label}: server ready -> sending 'exit'", flush=True)
        try:
            assert proc.stdin is not None
            proc.stdin.write("exit\n")
            proc.stdin.flush()
        except Exception:
            pass

    def reader() -> None:
        nonlocal fatal_reason
        unknown_mod_hits = 0
        capturing_fatal = False
        assert proc.stdout is not None
        with log_path.open("w", encoding="utf-8") as log_fp:
            for raw in proc.stdout:
                line = raw.rstrip("\r\n")
                log_fp.write(line + "\n")
                lines.append(line)
                if not re.match(r"^\d+\.\d+%\s+-\s+.+\s+-\s+\d+\.\d+%$", line) or line.endswith("0.0%") or line.endswith("100.0%"):
                    print(f"[{label}] {line}", flush=True)

                if abort_on_bridge_disable and fatal_reason is None and (
                    "An error occurred while loading PocketHosterAwgBridge" in line
                    or "Disabling Mod: PocketHosterAwgBridge" in line
                ):
                    fatal_reason = f"PocketHosterAwgBridge disabled: {line}"
                    proc.terminate()
                elif "The mod responsible is unknown and tModLoader must be restarted" in line:
                    unknown_mod_hits += 1
                    capturing_fatal = True
                    if unknown_mod_hits >= 2 and fatal_reason is None:
                        fatal_reason = f"Infinite unknown-mod reload loop: {line}"
                        proc.terminate()
                elif capturing_fatal and ("Exception:" in line or "Error:" in line):
                    capturing_fatal = False
                    if fatal_reason is None:
                        fatal_reason = f"Unrecoverable mod load error: {line}"
                        proc.terminate()
                elif is_server_ready(line):
                    if "server started" in line.lower() or "type 'help'" in line.lower():
                        send_exit_once()
                    else:
                        threading.Timer(1.0, send_exit_once).start()

    t = threading.Thread(target=reader, daemon=True)
    t.start()

    try:
        rc = proc.wait(timeout=timeout_sec)
    except subprocess.TimeoutExpired:
        fatal_reason = fatal_reason or f"{label} timed out after {timeout_sec}s"
        proc.terminate()
        try:
            rc = proc.wait(timeout=10)
        except subprocess.TimeoutExpired:
            proc.kill()
            rc = proc.wait()
    t.join(timeout=5)
    return rc, lines, fatal_reason


def write_enabled_json(mods_dir: Path, mod_ids: List[str]) -> None:
    mods_dir.mkdir(parents=True, exist_ok=True)
    (mods_dir / "enabled.json").write_text(json.dumps(mod_ids, indent=2) + "\n", encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--case-name", default="")
    parser.add_argument("--preset", default="medium-stars-starlight")
    parser.add_argument("--workshop-ids", default="")
    parser.add_argument("--world-size", default="small", choices=list(WORLD_SIZES.keys()))
    parser.add_argument("--terra-awg-dir", required=True)
    parser.add_argument("--tml-dir", required=True)
    parser.add_argument("--bridge-tmod", required=True)
    parser.add_argument("--net-compat-dll", required=True)
    parser.add_argument("--hide-android-so", default="")
    parser.add_argument("--steamcmd", required=True)
    parser.add_argument("--mod-cache-dir", required=True)
    parser.add_argument("--out-dir", required=True)
    parser.add_argument("--test-server-boot", action="store_true")
    args = parser.parse_args()

    out_dir = Path(args.out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    work_dir = out_dir / "work"
    stage1_dir = work_dir / "stage1"
    save_dir = work_dir / "SaveData"
    mods_dir = save_dir / "Mods"
    worlds_dir = save_dir / "Worlds"
    worlds_dir.mkdir(parents=True, exist_ok=True)

    raw_ids = [x.strip() for x in args.workshop_ids.split(",") if x.strip()]
    if raw_ids:
        workshop_ids = raw_ids
        preset_label = args.case_name or f"custom ({len(workshop_ids)} mods)"
    else:
        if args.preset not in PRESETS:
            raise ValueError(f"Unknown preset '{args.preset}' and no --workshop-ids provided")
        workshop_ids = PRESETS[args.preset]
        preset_label = args.case_name or args.preset

    width, height, autocreate_code, stage2_timeout, stage3_timeout = WORLD_SIZES[args.world_size]
    safe_case = re.sub(r"[^A-Za-z0-9_]+", "_", preset_label).strip("_") or "CI_AWG_Test"
    world_name = f"CI_{safe_case}"[:32]

    # 1. Download Workshop mods
    installed_mods = download_workshop_mods(
        workshop_ids=workshop_ids,
        steamcmd_bin=Path(args.steamcmd),
        cache_dir=Path(args.mod_cache_dir),
        mods_dir=mods_dir,
    )
    selected_mod_names = [m["name"] for m in installed_mods]

    # 2. Stage 1: Terra AWG v1.6.1
    base_wld, base_png, s1_elapsed = run_stage1_terra_awg(
        terra_awg_dir=Path(args.terra_awg_dir),
        stage_dir=stage1_dir,
        width=width,
        height=height,
        world_name=world_name,
        log_path=out_dir / "stage1-awg.log",
    )
    if base_png and base_png.is_file():
        shutil.copy2(base_png, out_dir / "base-preview.png")

    # 3. Stage 2: Headless Mod WorldGen via PocketHosterAwgBridge.tmod
    bridge_dest = mods_dir / "PocketHosterAwgBridge.tmod"
    shutil.copy2(Path(args.bridge_tmod), bridge_dest)
    write_enabled_json(mods_dir, selected_mod_names + ["PocketHosterAwgBridge"])

    target_wld = worlds_dir / f"{world_name}.wld"
    target_twld = worlds_dir / f"{world_name}.twld"
    modded_png = out_dir / "modded-preview.png"

    inject_cfg = work_dir / "awg-inject-serverconfig.txt"
    inject_cfg.write_text(
        "\n".join([
            f"world={target_wld}",
            f"worldpath={worlds_dir}",
            f"modpath={mods_dir}",
            f"autocreate={autocreate_code}",
            f"worldname={world_name}",
            "difficulty=0",
            "maxplayers=1",
            "port=17779",
            "ip=127.0.0.1",
            "upnp=0",
            "noupnp=1",
            "secure=0",
        ]) + "\n",
        encoding="utf-8",
    )

    common_env = {
        "DOTNET_STARTUP_HOOKS": str(Path(args.net_compat_dll).resolve()),
        "DOTNET_TieredPGO": "0",
        "DOTNET_CLI_TELEMETRY_OPTOUT": "1",
        "TERM": "dumb",
    }
    if args.hide_android_so and Path(args.hide_android_so).is_file():
        common_env["LD_PRELOAD"] = str(Path(args.hide_android_so).resolve())
        common_env["HIDE_ANDROID_EXE"] = shutil.which("dotnet") or "/usr/bin/dotnet"
        common_env["HIDE_ANDROID_DEBUG"] = "1"

    stage2_env = dict(common_env)
    stage2_env["POCKET_HOSTER_AWG_WLD"] = str(base_wld)
    stage2_env["POCKET_HOSTER_AWG_MAP_OUT"] = str(modded_png)

    t2_start = time.monotonic()
    s2_rc, s2_lines, s2_fatal = run_tml_server(
        label="Stage2-ModGen",
        tml_dir=Path(args.tml_dir),
        save_dir=save_dir,
        config_path=inject_cfg,
        extra_env=stage2_env,
        log_path=out_dir / "stage2-modgen.log",
        timeout_sec=stage2_timeout,
        abort_on_bridge_disable=True,
    )
    s2_elapsed = time.monotonic() - t2_start

    tml_server_log = Path(args.tml_dir) / "tModLoader-Logs" / "server.log"
    if tml_server_log.is_file():
        shutil.copy2(tml_server_log, out_dir / "stage2-tml-server.log")

    if bridge_dest.exists():
        bridge_dest.unlink()
    write_enabled_json(mods_dir, selected_mod_names)

    # 4. Stage 3: Normal server boot check (optional)
    s3_rc = None
    s3_lines: List[str] = []
    s3_fatal: Optional[str] = None
    s3_elapsed = 0.0
    if args.test_server_boot and s2_fatal is None and target_wld.is_file():
        boot_cfg = work_dir / "boot-serverconfig.txt"
        boot_cfg.write_text(
            "\n".join([
                f"world={target_wld}",
                f"worldpath={worlds_dir}",
                f"modpath={mods_dir}",
                "maxplayers=8",
                "port=17780",
                "ip=127.0.0.1",
                "upnp=0",
                "noupnp=1",
                "secure=0",
            ]) + "\n",
            encoding="utf-8",
        )
        t3_start = time.monotonic()
        s3_rc, s3_lines, s3_fatal = run_tml_server(
            label="Stage3-Boot",
            tml_dir=Path(args.tml_dir),
            save_dir=save_dir,
            config_path=boot_cfg,
            extra_env=common_env,
            log_path=out_dir / "stage3-boot.log",
            timeout_sec=stage3_timeout,
            abort_on_bridge_disable=False,
        )
        s3_elapsed = time.monotonic() - t3_start
        if tml_server_log.is_file():
            shutil.copy2(tml_server_log, out_dir / "stage3-tml-server.log")

    if target_wld.is_file():
        shutil.copy2(target_wld, out_dir / target_wld.name)
    if target_twld.is_file():
        shutil.copy2(target_twld, out_dir / target_twld.name)

    def extract_matching(lines: List[str], prefix: str) -> List[str]:
        return [l for l in lines if prefix in l]

    netcompat_lines = sorted(set(extract_matching(s2_lines + s3_lines, "[PocketHoster.NetCompat]")))
    bridge_disabled_vanilla = extract_matching(s2_lines, "[AWG Bridge] Disabled ")
    bridge_genvars = extract_matching(s2_lines, "[AWG Bridge] Reconstructed GenVars:")
    bridge_tiles = extract_matching(s2_lines, "[AWG Bridge] Modded tiles placed by mod:")
    bridge_chests = extract_matching(s2_lines, "[AWG Bridge] Verified ")
    bridge_isolated = extract_matching(s2_lines, "[AWG Bridge] Isolated ")
    disabled_mods_s2 = sorted(set(
        m.group(1) for l in s2_lines
        if (m := re.search(r"An error occurred while loading ([A-Za-z0-9_]+)", l))
    ))
    disabled_mods_s3 = sorted(set(
        m.group(1) for l in s3_lines
        if (m := re.search(r"An error occurred while loading ([A-Za-z0-9_]+)", l))
    ))
    nre_s2 = [l for l in s2_lines if "NullReferenceException" in l or "Object reference not set" in l]

    failures: List[str] = []
    if s2_fatal:
        failures.append(f"Stage 2 fatal: {s2_fatal}")
    if not target_wld.is_file() or target_wld.stat().st_size == 0:
        failures.append("Stage 2 did not produce a non-empty .wld file")
    if not bridge_disabled_vanilla:
        failures.append("PocketHosterAwgBridge did not execute (no 'Disabled N vanilla passes' log)")
    if not modded_png.is_file() or modded_png.stat().st_size == 0:
        failures.append("modded-preview.png was not rendered")
    if disabled_mods_s2:
        failures.append(f"Mod(s) auto-disabled during Stage 2: {', '.join(disabled_mods_s2)}")
    if nre_s2:
        failures.append(f"Stage 2 had {len(nre_s2)} NullReferenceException(s)")
    if args.test_server_boot:
        if s3_fatal:
            failures.append(f"Stage 3 boot fatal: {s3_fatal}")
        elif not any(is_server_ready(l) for l in s3_lines):
            failures.append(f"Stage 3 normal server boot never reached 'Listening on port' (rc={s3_rc})")
        if disabled_mods_s3:
            failures.append(f"Mod(s) auto-disabled during Stage 3 boot: {', '.join(disabled_mods_s3)}")

    passed = not failures
    wld_mb = round(target_wld.stat().st_size / 1048576.0, 2) if target_wld.is_file() else 0.0
    twld_kb = (target_twld.stat().st_size // 1024) if target_twld.is_file() else 0
    png_kb = (modded_png.stat().st_size // 1024) if modded_png.is_file() else 0

    summary_data: Dict[str, Any] = {
        "case_name": preset_label,
        "world_size": args.world_size,
        "dimensions": f"{width}x{height}",
        "passed": passed,
        "mod_count": len(installed_mods),
        "mods": installed_mods,
        "stage1_sec": round(s1_elapsed, 1),
        "stage2_sec": round(s2_elapsed, 1),
        "stage2_rc": s2_rc,
        "stage3_tested": bool(args.test_server_boot),
        "stage3_sec": round(s3_elapsed, 1),
        "stage3_rc": s3_rc,
        "wld_mb": wld_mb,
        "twld_kb": twld_kb,
        "modded_png_kb": png_kb,
        "bridge_vanilla_skip": bridge_disabled_vanilla[-1] if bridge_disabled_vanilla else "",
        "genvars": bridge_genvars[-1] if bridge_genvars else "",
        "modded_tiles": bridge_tiles[-1] if bridge_tiles else "",
        "chests": bridge_chests[-1] if bridge_chests else "",
        "isolated_warnings": bridge_isolated[:10],
        "netcompat_redirects": netcompat_lines,
        "disabled_mods_s2": disabled_mods_s2,
        "disabled_mods_s3": disabled_mods_s3,
        "failures": failures,
    }
    (out_dir / "summary.json").write_text(json.dumps(summary_data, indent=2) + "\n", encoding="utf-8")

    summary_lines = [
        f"## AWG + Mod WorldGen CI Emulation: `{preset_label}` ({'PASSED' if passed else 'FAILED'})",
        "",
        f"- **World Size:** `{args.world_size}` (`{width}x{height}`)",
        f"- **Timings:** Stage 1 `{s1_elapsed:.1f}s` | Stage 2 `{s2_elapsed:.1f}s` (rc `{s2_rc}`)"
        + (f" | Stage 3 Boot `{s3_elapsed:.1f}s` (rc `{s3_rc}`)" if args.test_server_boot else ""),
        f"- **Output World:** `{target_wld.name}` ({wld_mb:.2f} MB) + `.twld` ({twld_kb} KB) | Preview: `modded-preview.png` ({png_kb} KB)",
        "",
        "### Tested Mods",
        "| Mod | Version | Built For tML | Workshop ID | Size |",
        "| --- | --- | --- | --- | --- |",
    ]
    for m in installed_mods:
        summary_lines.append(
            f"| `{m['name']}` | `{m['version']}` | `{m['loader_version']}` | `{m['workshop_id']}` | {m['size_kb']} KB |"
        )

    summary_lines += ["", "### Diagnostics"]
    for label, bucket in [
        ("Bridge Vanilla Skip", bridge_disabled_vanilla[-1:]),
        ("Reconstructed GenVars", bridge_genvars[-1:]),
        ("Modded Tiles Placed", bridge_tiles[-1:]),
        ("Chest Integrity", bridge_chests[-1:]),
        ("Isolated Pass Warnings", bridge_isolated[:5]),
        ("NetCompat Redirects", netcompat_lines),
    ]:
        if bucket:
            summary_lines.append(f"- **{label}:**")
            for item in bucket:
                summary_lines.append(f"  - `{item}`")

    if failures:
        summary_lines += ["", "### Failures"]
        for f in failures:
            summary_lines.append(f"- {f}")

    summary_md = "\n".join(summary_lines) + "\n"
    (out_dir / "summary.md").write_text(summary_md, encoding="utf-8")
    step_summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if step_summary:
        with open(step_summary, "a", encoding="utf-8") as fp:
            fp.write(summary_md)

    print("\n" + summary_md, flush=True)
    return 0 if passed else 1


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
"""
End-to-end GitHub Actions emulator for tML-Pocket-Hoster's Terra AWG + Mod WorldGen pipeline.

Runs the exact same 3-stage pipeline as Android/Desktop on ubuntu-latest without building an APK:
  Stage 1: Terra AWG v1.6.1 generates a custom base .wld + base map PNG (with optional INI overrides)
  Stage 2: Headless tModLoader.dll -server with PocketHosterAwgBridge.tmod + PocketHoster.NetCompat.dll
           (+ PocketHoster.Net10Runtime.dll) + optional hide_android.so injects selected mods'
           GenPasses & PostWorldGen(), settles liquids, and renders modded-preview.png
  Stage 3: Strips PocketHosterAwgBridge.tmod and boots the generated .wld + .twld as a normal
           dedicated server to verify clean world load, SubworldLibrary, and zero crash/reload loops.

Strict universal verification gates:
  - Every requested mod reaches Finalizing Content in both Stage 2 and Stage 3 (zero reloads/skips)
  - Zero isolated GenPass failures or NullReferenceExceptions during WorldGen
  - Complete Stage 2 & Stage 3 world load (Loading world data: 100%, PreWorldGen, liquid settle,
    non-empty .twld, intact .wld size, zero Stage 3 fallback/recreation)
  - GenVars sanity (surface, dungeon, snow, jungle, desert bounds)
  - Biome creation verification (total modded tiles, per-mod tile floor for worldgen content mods,
    chest survival ratio, and modded-preview.png decode/dimension/void-corruption inspection)
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import signal
import struct
import subprocess
import sys
import threading
import time
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple


PRESETS: Dict[str, List[str]] = {
    "01-net10-compat": [
        "2760520795",  # Particle Library (skipping 9999.0 1.4.5 preview -> stable 1.4.4.9)
        "2909886416",  # Thorium Mod
    ],
    "02-calamity-infernum": [
        "2824688072",  # Calamity Mod
        "2824688266",  # Calamity Mod Music (required by Calamity Mod)
        "3222493606",  # Luminance
        "2785100219",  # Subworld Library
        "3459129920",  # Calamity Mod Infernum Mode
        "2838015851",  # Catalyst Mod
        "3241967932",  # Calamity: Hunt of the Old God
    ],
    "03-heavy-calamity-mega": [
        "2824688072",  # Calamity Mod
        "2824688266",  # Calamity Mod Music
        "2909886416",  # Thorium Mod
        "2570931073",  # Fargo's Mutant Mod
        "3478363753",  # DAYBREAK
        "2782337219",  # Fargo's Music Mod (required by Fargo's Souls)
        "2802867430",  # Fargo's Best of Both Worlds / FargoSeeds (required by Fargo's Souls)
        "2815540735",  # Fargo's Souls Mod
        "3044249615",  # Calamity - Fargo's Souls DLC
        "3222493606",  # Luminance
        "2785100219",  # Subworld Library
        "2995193002",  # Calamity: Wrath of the Gods
        "2563862309",  # The Stars Above
        "2790924965",  # Structure Helper
        "3703340292",  # Split
    ],
    "04-heavy-non-calamity": [
        "2790924965",  # Structure Helper
        "2785100219",  # Subworld Library
        "2909886416",  # Thorium Mod
        "2984622072",  # Starlight River
        "2833852432",  # Spooky Mod
        "2563862309",  # The Stars Above
        "3703340292",  # Split
    ],
    "05-redemption-pack": [
        "2776422822",  # Impact Library (required by Redemption)
        "2760520795",  # Particle Library (required by Redemption)
        "2790924965",  # Structure Helper (required by Redemption)
        "2785100219",  # Subworld Library (required by Redemption)
        "2988092558",  # [VSC Framework] Dialect (required by Redemption)
        "2893332653",  # Mod of Redemption
        "2909886416",  # Thorium Mod
    ],
    "06-sots-calamity-qol": [
        "2843112914",  # Secrets of the Shadows
        "2824688072",  # Calamity Mod
        "2824688266",  # Calamity Mod Music (required by Calamity Mod)
        "2909886416",  # Thorium Mod
        "2908170107",  # SerousCommonLib
        "2563309347",  # Magic Storage
        "2599842771",  # AlchemistNPC Lite
    ],
    "07-spirit-fables-spooky": [
        "2790924965",  # Structure Helper
        "3449149200",  # Spirit Music Mod (required by Spirit Reforged)
        "3449158983",  # Spirit Reforged
        "3449156562",  # Calamity Fables
        "2833852432",  # Spooky Mod
        "2909886416",  # Thorium Mod
    ],
    "08-remnants-overhaul": [
        "2790924965",  # Structure Helper
        "2785100219",  # Subworld Library
        "2877696929",  # Wombat's General Improvements (required by Remnants)
        "3696148536",  # Remnants
        "3449149200",  # Spirit Music Mod (required by Spirit Reforged)
        "3449158983",  # Spirit Reforged
        "2909886416",  # Thorium Mod
        "2563862309",  # The Stars Above
    ],
    "09-awg-shattered-stress": [
        "2790924965",  # Structure Helper
        "2785100219",  # Subworld Library
        "2909886416",  # Thorium Mod
        "2563862309",  # The Stars Above
        "2984622072",  # Starlight River
    ],
    "10-awg-patches-stress": [
        "2824688072",  # Calamity Mod
        "2824688266",  # Calamity Mod Music (required by Calamity Mod)
        "2909886416",  # Thorium Mod
        "2908170107",  # SerousCommonLib
        "2563309347",  # Magic Storage
        "2599842771",  # AlchemistNPC Lite
        "2570931073",  # Fargo's Mutant Mod
    ],
}

# Content mods guaranteed to place main-overworld modded tiles during WorldGen.
# Pure library, QOL, music, or subworld-only mods are intentionally excluded to avoid false positives.
EXPECTED_WORLDGEN_TILE_MODS: Dict[str, int] = {
    "ThoriumMod": 200,
    "CalamityMod": 500,
    "InfernumMode": 200,
    "StarlightRiver": 200,
    "Spooky": 200,
    "Split": 100,
    "Redemption": 200,
    "SOTS": 200,
    "SpiritReforged": 200,
    "CalamityFables": 100,
    "Remnants": 200,
}

# (width, height, autocreate_code, stage2_timeout_sec, stage3_timeout_sec)
WORLD_SIZES: Dict[str, Tuple[int, int, int, int, int]] = {
    "small": (4200, 1200, 1, 420, 240),
    "medium": (6400, 1800, 2, 540, 300),
    "large": (8400, 2400, 3, 780, 360),
}

DIFFICULTY_CODES: Dict[str, int] = {
    "classic": 0,
    "normal": 0,
    "expert": 1,
    "master": 2,
    "journey": 3,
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


def parse_ver_tuple(ver: str) -> Tuple[int, ...]:
    nums = [int(x) for x in re.findall(r"\d+", ver or "")]
    return tuple(nums)


def is_preview_tmod_version(ver_tuple: Tuple[int, ...], rel_path: str) -> bool:
    # tModLoader 1.4.5 preview depots use loaderVersion 9999.0 (or folder 9999.* / 1.4.5 / preview)
    if ver_tuple and ver_tuple[0] >= 9000:
        return True
    low = rel_path.lower().replace("\\", "/")
    return "/9999." in f"/{low}" or "/1.4.5" in f"/{low}" or "/preview" in f"/{low}"


def pick_best_tmod(item_dir: Path, max_tml_ver: Tuple[int, ...] = (2026, 12, 99, 99)) -> Optional[Path]:
    tmods = sorted(p for p in item_dir.rglob("*.tmod") if p.is_file())
    if not tmods:
        return None
    if len(tmods) == 1:
        return tmods[0]

    scored = []
    for p in tmods:
        rel = str(p.relative_to(item_dir))
        folder_tup = version_tuple_from_path(p)
        try:
            _name, _mver, loader_ver = read_tmod_header(p)
            hdr_tup = parse_ver_tuple(loader_ver)
        except Exception:
            hdr_tup = folder_tup

        eff_tup = hdr_tup or folder_tup
        is_preview = is_preview_tmod_version(eff_tup, rel) or is_preview_tmod_version(folder_tup, rel)
        padded = (eff_tup + (0, 0, 0, 0))[:4]
        max_pad = (max_tml_ver + (99, 99, 99, 99))[:4]
        compatible = (not is_preview) and (padded <= max_pad)
        # Prefer: 1) compatible 1.4.4.9 stable (not 9999.0), 2) non-preview, 3) highest loader/folder version, 4) size
        scored.append((1 if compatible else 0, 0 if is_preview else 1, padded, folder_tup, p.stat().st_size, p))

    scored.sort(key=lambda x: x[:5], reverse=True)
    return scored[0][5]


def parse_awg_overrides(raw: str) -> Dict[str, str]:
    overrides: Dict[str, str] = {}
    for item in raw.split(","):
        part = item.strip()
        if not part or "=" not in part:
            continue
        k, v = part.split("=", 1)
        k = k.strip()
        v = v.strip()
        if k and v:
            overrides[k] = v
    return overrides


def download_workshop_mods(
    workshop_ids: List[str],
    steamcmd_bin: Path,
    cache_dir: Path,
    mods_dir: Path,
    case_key: str = "",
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
        if case_key:
            jitter = int(hashlib.sha256(case_key.encode("utf-8")).hexdigest()[:4], 16) % 13
            if jitter > 0:
                print(f"[Harness] Staggering steamcmd login by {jitter}s for parallel burst safety...", flush=True)
                time.sleep(jitter)

        print(f"[Harness] Downloading {len(missing_ids)} Workshop mod(s) via steamcmd: {', '.join(missing_ids)}", flush=True)
        for attempt in range(1, 5):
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
            backoff = min(30, 5 * attempt)
            print(
                f"[Harness] steamcmd attempt {attempt}/4 (rc={proc.returncode}) still missing {still_missing}; retrying in {backoff}s...",
                flush=True,
            )
            missing_ids = still_missing
            time.sleep(backoff)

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


def update_ini_key(text: str, key: str, value: str, only_if_present: bool = False) -> Tuple[str, bool]:
    pattern = re.compile(rf"(?im)^\s*{re.escape(key)}\s*=.*$")
    line = f"{key} = {value}"
    if pattern.search(text):
        return pattern.sub(line, text, count=1), True
    if only_if_present:
        return text, False
    sep = "" if (not text or text.endswith("\n")) else "\n"
    return f"{text}{sep}{line}\n", True


def run_stage1_terra_awg(
    terra_awg_dir: Path,
    stage_dir: Path,
    width: int,
    height: int,
    world_name: str,
    awg_overrides: Dict[str, str],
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

    WORLD_KEYS = {"name", "seed", "width", "height", "mode", "evil", "home"}
    EXTRA_KEYS = {"map"}

    default_ini = next((p for p in [terra_awg_dir / "terra-awg.ini", exe.parent / "terra-awg.ini"] if p.is_file()), None)
    if default_ini:
        ini_text = default_ini.read_text(encoding="utf-8", errors="replace")
        has_template = bool(ini_text.strip())
    else:
        has_template = False
        ini_text = ""

    core_settings = {
        "name": world_name,
        "seed": awg_overrides.get("seed", "RANDOM"),
        "width": str(width),
        "height": str(height),
        "mode": awg_overrides.get("mode", "classic"),
        "evil": awg_overrides.get("evil", "RANDOM"),
    }

    applied_extra = []
    if has_template:
        for k, v in core_settings.items():
            ini_text, _ = update_ini_key(ini_text, k, v, only_if_present=False)
        ini_text, _ = update_ini_key(ini_text, "map", "true", only_if_present=False)
        for k, v in awg_overrides.items():
            if k.lower() in core_settings or k.lower() in EXTRA_KEYS:
                continue
            ini_text, applied = update_ini_key(ini_text, k, v, only_if_present=True)
            if applied:
                applied_extra.append(f"{k}={v}")
            else:
                print(f"[Harness] Note: INI key '{k}' not present in terra-awg v1.6.1 template; skipped.", flush=True)
    else:
        # Build canonical terra-awg v1.6.1 INI with exact [world], [variation], and [extra] sections
        world_lines = ["[world]"] + [f"{k} = {v}" for k, v in core_settings.items()]
        var_lines = ["[variation]"]
        for k, v in awg_overrides.items():
            kl = k.lower()
            if kl in WORLD_KEYS or kl in EXTRA_KEYS:
                continue
            var_lines.append(f"{k} = {v}")
            applied_extra.append(f"{k}={v}")
        extra_lines = ["[extra]", "map = true"]
        ini_text = "\n".join(world_lines + [""] + var_lines + [""] + extra_lines) + "\n"

    (stage_dir / "terra-awg.ini").write_text(ini_text, encoding="utf-8")

    extra_label = f" ({', '.join(applied_extra)})" if applied_extra else ""
    print(f"[Harness] Stage 1: Running {exe} ({width}x{height}, mode={core_settings['mode']}){extra_label}...", flush=True)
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
    if base_png and base_png.is_file():
        with base_png.open("rb") as fp:
            hdr = fp.read(24)
        if len(hdr) >= 24 and hdr[:8] == b"\x89PNG\r\n\x1a\n" and hdr[12:16] == b"IHDR":
            pw, ph = struct.unpack(">II", hdr[16:24])
            if (pw, ph) != (width, height):
                raise RuntimeError(f"Stage 1 Terra AWG produced {pw}x{ph} instead of requested {width}x{height} (check [world] in terra-awg.ini)")
    print(
        f"[Harness] Stage 1 complete in {elapsed:.1f}s: {wlds[0].name} ({wlds[0].stat().st_size / 1048576:.2f} MB, {width}x{height})"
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


def _kill_process_group(pgid: int, sig: int) -> None:
    try:
        os.killpg(pgid, sig)
    except ProcessLookupError:
        pass
    except Exception:
        pass


def run_tml_server(
    label: str,
    tml_dir: Path,
    save_dir: Path,
    config_path: Path,
    extra_env: Dict[str, str],
    log_path: Path,
    timeout_sec: int = 480,
    abort_on_bridge_disable: bool = False,
    stall_timeout_sec: int = 240,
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
    last_activity = [time.monotonic()]
    last_status = [""]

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
        start_new_session=True,
    )
    pgid = proc.pid

    def send_sigterm_if_still_running() -> None:
        if proc.poll() is None:
            print(f"[Harness] {label}: parent still alive after 'exit' (stdin shared with subserver) -> sending SIGTERM to parent pid {proc.pid}", flush=True)
            try:
                os.kill(proc.pid, signal.SIGTERM)
            except Exception:
                pass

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
        t_sig = threading.Timer(5.0, send_sigterm_if_still_running)
        t_sig.daemon = True
        t_sig.start()

    def reader() -> None:
        nonlocal fatal_reason
        unknown_mod_hits = 0
        capturing_fatal = False
        assert proc.stdout is not None
        with log_path.open("w", encoding="utf-8") as log_fp:
            for raw in proc.stdout:
                last_activity[0] = time.monotonic()
                line = raw.rstrip("\r\n")
                log_fp.write(line + "\n")
                log_fp.flush()
                lines.append(line)
                if line.strip():
                    last_status[0] = line.strip()[:140]
                if not re.match(r"^\d+\.\d+%\s+-\s+.+\s+-\s+\d+\.\d+%$", line) or line.endswith("0.0%") or line.endswith("100.0%"):
                    print(f"[{label}] {line}", flush=True)

                if abort_on_bridge_disable and fatal_reason is None and (
                    "An error occurred while loading PocketHosterAwgBridge" in line
                    or "Disabling Mod: PocketHosterAwgBridge" in line
                ):
                    fatal_reason = f"PocketHosterAwgBridge disabled: {line}"
                    _kill_process_group(pgid, signal.SIGTERM)
                elif "The mod responsible is unknown and tModLoader must be restarted" in line:
                    unknown_mod_hits += 1
                    capturing_fatal = True
                    if unknown_mod_hits >= 2 and fatal_reason is None:
                        fatal_reason = f"Infinite unknown-mod reload loop: {line}"
                        _kill_process_group(pgid, signal.SIGTERM)
                elif capturing_fatal and ("Exception:" in line or "Error:" in line):
                    capturing_fatal = False
                    if fatal_reason is None:
                        fatal_reason = f"Unrecoverable mod load error: {line}"
                        _kill_process_group(pgid, signal.SIGTERM)
                elif is_server_ready(line):
                    if "server started" in line.lower() or "type 'help'" in line.lower():
                        send_exit_once()
                    else:
                        t_ex = threading.Timer(1.0, send_exit_once)
                        t_ex.daemon = True
                        t_ex.start()

    t = threading.Thread(target=reader, daemon=True)
    t.start()

    deadline = time.monotonic() + timeout_sec
    rc = None
    while rc is None:
        try:
            rc = proc.wait(timeout=2.0)
        except subprocess.TimeoutExpired:
            now = time.monotonic()
            if now >= deadline:
                fatal_reason = fatal_reason or f"{label} timed out after {timeout_sec}s (last: {last_status[0]})"
                _kill_process_group(pgid, signal.SIGTERM)
                try:
                    rc = proc.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    _kill_process_group(pgid, signal.SIGKILL)
                    rc = proc.wait()
            elif stall_timeout_sec > 0 and not exit_sent.is_set() and (now - last_activity[0]) >= stall_timeout_sec:
                fatal_reason = fatal_reason or f"{label} stalled for {stall_timeout_sec}s with no output (stuck at: {last_status[0]})"
                _kill_process_group(pgid, signal.SIGTERM)
                try:
                    rc = proc.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    _kill_process_group(pgid, signal.SIGKILL)
                    rc = proc.wait()

    _kill_process_group(pgid, signal.SIGTERM)
    t.join(timeout=3)
    if t.is_alive():
        _kill_process_group(pgid, signal.SIGKILL)
        t.join(timeout=3)
    return rc, lines, fatal_reason


def write_enabled_json(mods_dir: Path, mod_ids: List[str]) -> None:
    mods_dir.mkdir(parents=True, exist_ok=True)
    (mods_dir / "enabled.json").write_text(json.dumps(mod_ids, indent=2) + "\n", encoding="utf-8")


# ==============================================================================
# Strict Universal Verification Functions
# ==============================================================================

def parse_mod_load_audit(lines: List[str], server_log_lines: List[str]) -> Dict[str, Any]:
    """Audits mod loading using the parent server.log (when present, immune to SubworldLibrary child stdout) + stdout."""
    # Use 'Constructing Mods...' (logged strictly ONCE per mod-load pass; tML logs 'Finding Mods...'
    # twice per clean startup — once in ModOrganizer.FindMods() and again in ModLoader.Load()).
    use_server_log = any("[tML]: Constructing Mods..." in l for l in server_log_lines)
    primary = server_log_lines if use_server_log else lines

    if use_server_log:
        cycle_indices = [i for i, l in enumerate(primary) if "[tML]: Constructing Mods..." in l]
    else:
        cycle_indices = [i for i, l in enumerate(primary) if l.strip() == "Constructing Mods..."]

    reload_cycles = max(0, len(cycle_indices) - 1)
    final_slice = primary[cycle_indices[-1]:] if cycle_indices else primary

    finalized_mods: List[str] = []
    seen_finalized = set()
    for l in final_slice:
        if use_server_log:
            m = re.search(r"\[tML\]: Finalizing Content:\s+([A-Za-z0-9_]+)\s+\(", l)
            if m:
                name = m.group(1).strip()
                if name.lower() != "modloader" and name.lower() not in seen_finalized:
                    seen_finalized.add(name.lower())
                    finalized_mods.append(name)
        else:
            m = re.match(r"^\s*Finalizing Content:\s+(.+?)\s+v\d+", l)
            if m:
                name = m.group(1).strip()
                if name.lower() != "tmodloader" and name.lower() not in seen_finalized:
                    seen_finalized.add(name.lower())
                    finalized_mods.append(name)

    combined = lines + server_log_lines
    disabled_mods = set()
    skip_reasons: List[str] = []
    seen_reasons = set()

    def add_reason(msg: str) -> None:
        key = msg.strip()
        if key and key not in seen_reasons and len(skip_reasons) < 12:
            seen_reasons.add(key)
            skip_reasons.append(key)

    for l in combined:
        if m := re.search(r"An error occurred while loading ([A-Za-z0-9_]+)", l):
            disabled_mods.add(m.group(1))
            add_reason(l)
        elif m := re.search(r"Disabling Mod:\s*([A-Za-z0-9_ ]+)", l):
            disabled_mods.add(m.group(1).strip())
            add_reason(l)
        elif "have been automatically disabled" in l:
            add_reason(l)
        elif re.search(r"(Missing mod:|Could not find mod|requires mod|was built for tModLoader|This mod requires)", l, re.IGNORECASE):
            add_reason(l)

    return {
        "reload_cycles": reload_cycles,
        "finalized_mods": finalized_mods,
        "finalized_count": len(finalized_mods),
        "disabled_mods": sorted(disabled_mods),
        "skip_reasons": skip_reasons,
    }


def parse_per_mod_tiles(tile_line: str) -> Dict[str, int]:
    """Parses '[AWG Bridge] Modded tiles placed by mod: ThoriumMod=69015, CalamityMod=120000'."""
    out: Dict[str, int] = {}
    prefix = "[AWG Bridge] Modded tiles placed by mod:"
    if prefix not in tile_line:
        return out
    body = tile_line.split(prefix, 1)[1].strip()
    for part in body.split(","):
        p = part.strip()
        if "=" not in p:
            continue
        k, v = p.split("=", 1)
        k = k.strip()
        try:
            out[k] = int(v.strip())
        except ValueError:
            pass
    return out


def parse_chest_stats(chest_line: str) -> Optional[Tuple[int, int, int]]:
    """Parses '[AWG Bridge] Verified 139 valid chests (pruned 1 orphaned chests, 0 signs).'."""
    m = re.search(r"Verified\s+(\d+)\s+valid chests\s*\(pruned\s+(\d+)\s+orphaned chests,\s*(\d+)\s+signs\)", chest_line)
    if not m:
        return None
    return int(m.group(1)), int(m.group(2)), int(m.group(3))


def parse_genvars(genvars_line: str) -> Optional[Dict[str, Any]]:
    """Parses '[AWG Bridge] Reconstructed GenVars: size=..., surface=[..], ...'."""
    m = re.search(
        r"size=(\d+)x(\d+),\s*surface=\[(\d+)\.\.(\d+)\],\s*islands=(\d+),\s*"
        r"dungeon=\[(\d+)\.\.(\d+),(\d+)\.\.(\d+)\]\s*\(side=(-?\d+)\),\s*"
        r"snow=\[(\d+)\.\.(\d+),(\d+)\.\.(\d+)\],\s*jungle=\[(\d+)\.\.(\d+)\],\s*"
        r"shimmer=\((\d+),(\d+)\),\s*desert=\{X:(-?\d+)\s+Y:(-?\d+)\s+Width:(\d+)\s+Height:(\d+)\}",
        genvars_line,
    )
    if not m:
        return None
    return {
        "width": int(m.group(1)),
        "height": int(m.group(2)),
        "surface_min": int(m.group(3)),
        "surface_max": int(m.group(4)),
        "islands": int(m.group(5)),
        "dungeon_x0": int(m.group(6)),
        "dungeon_x1": int(m.group(7)),
        "dungeon_y0": int(m.group(8)),
        "dungeon_y1": int(m.group(9)),
        "dungeon_side": int(m.group(10)),
        "snow_x0": int(m.group(11)),
        "snow_x1": int(m.group(12)),
        "jungle_x0": int(m.group(15)),
        "jungle_x1": int(m.group(16)),
        "desert_w": int(m.group(21)),
        "desert_h": int(m.group(22)),
    }


def inspect_map_png(png_path: Path, expected_w: int, expected_h: int, is_shattered: bool = False) -> Dict[str, Any]:
    """Verifies modded-preview.png dimensions, decode health, color richness, and absence of void wipes."""
    info: Dict[str, Any] = {
        "ok": False,
        "width": 0,
        "height": 0,
        "black_pct": 0.0,
        "underground_solid_pct": 0.0,
        "distinct_colors": 0,
        "error": "",
    }
    if not png_path.is_file() or png_path.stat().st_size < 64:
        info["error"] = "modded-preview.png missing or empty"
        return info

    # Fast PNG signature + IHDR check (works even without Pillow)
    with png_path.open("rb") as fp:
        hdr = fp.read(24)
    if len(hdr) < 24 or hdr[:8] != b"\x89PNG\r\n\x1a\n" or hdr[12:16] != b"IHDR":
        info["error"] = "modded-preview.png has invalid PNG/IHDR header"
        return info
    w, h = struct.unpack(">II", hdr[16:24])
    info["width"] = w
    info["height"] = h
    if w != expected_w or h != expected_h:
        info["error"] = f"modded-preview.png dimensions {w}x{h} != expected {expected_w}x{expected_h}"
        return info

    try:
        from PIL import Image
    except ImportError:
        info["ok"] = True
        info["underground_solid_pct"] = -1.0
        return info

    try:
        with Image.open(png_path) as im:
            rgb = im.convert("RGB")
            if rgb.size != (expected_w, expected_h):
                info["error"] = f"Decoded PNG size {rgb.size} != {(expected_w, expected_h)}"
                return info

            # Downsample uniformly (every 4th pixel) for fast, low-RAM audit (~1M pixels -> ~65k samples)
            px = rgb.load()
            step_x = max(1, expected_w // 420)
            step_y = max(1, expected_h // 120)
            total_samples = 0
            black_samples = 0
            ug_samples = 0
            ug_non_bg = 0
            ug_y0 = int(expected_h * 0.35)
            ug_y1 = int(expected_h * 0.85)
            colors = set()

            # AwgBridgeSystem background RGB constants (sky, dirt-bg, rock-bg)
            bg_set = {(155, 209, 255), (98, 70, 52), (74, 74, 78)}

            for y in range(0, expected_h, step_y):
                in_ug = ug_y0 <= y <= ug_y1
                for x in range(0, expected_w, step_x):
                    c = px[x, y]
                    total_samples += 1
                    colors.add(c)
                    if c == (0, 0, 0):
                        black_samples += 1
                    if in_ug:
                        ug_samples += 1
                        if c not in bg_set and c != (0, 0, 0):
                            ug_non_bg += 1

            black_pct = (100.0 * black_samples / max(1, total_samples))
            ug_solid_pct = (100.0 * ug_non_bg / max(1, ug_samples))
            info["black_pct"] = round(black_pct, 2)
            info["underground_solid_pct"] = round(ug_solid_pct, 1)
            info["distinct_colors"] = len(colors)

            if black_pct > 5.0:
                info["error"] = f"modded-preview.png has {black_pct:.1f}% pure-black corrupted/void pixels"
                return info
            if len(colors) < 12:
                info["error"] = f"modded-preview.png has only {len(colors)} distinct colors (blank/corrupted render)"
                return info
            min_ug_solid = 8.0 if is_shattered else 20.0
            if ug_solid_pct < min_ug_solid:
                info["error"] = f"Underground solid/wall coverage collapsed to {ug_solid_pct:.1f}% (<{min_ug_solid:.0f}%, possible biome wipe/void)"
                return info

            info["ok"] = True
            return info
    except Exception as ex:
        info["error"] = f"Failed to decode modded-preview.png: {ex}"
        return info


def evaluate_run(
    *,
    preset_label: str,
    world_size: str,
    width: int,
    height: int,
    awg_overrides: Dict[str, str],
    installed_mods: List[Dict[str, str]],
    base_wld: Path,
    target_wld: Path,
    target_twld: Path,
    modded_png: Path,
    s1_elapsed: float,
    s2_elapsed: float,
    s2_rc: int,
    s2_lines: List[str],
    s2_server_log_lines: List[str],
    s2_fatal: Optional[str],
    test_server_boot: bool,
    s3_elapsed: float,
    s3_rc: Optional[int],
    s3_lines: List[str],
    s3_server_log_lines: List[str],
    s3_fatal: Optional[str],
) -> Dict[str, Any]:
    """Runs all strict universal verification gates and returns structured summary_data."""

    def extract_matching(lines: List[str], prefix: str) -> List[str]:
        return [l for l in lines if prefix in l]

    selected_mod_names = [m["name"] for m in installed_mods]
    netcompat_lines = sorted(set(extract_matching(s2_lines + s3_lines, "[PocketHoster.NetCompat]")))
    bridge_disabled_vanilla = extract_matching(s2_lines, "[AWG Bridge] Disabled ")
    bridge_genvars = extract_matching(s2_lines, "[AWG Bridge] Reconstructed GenVars:")
    bridge_preworldgen = extract_matching(s2_lines, "[AWG Bridge] Re-ran SystemLoader.PreWorldGen()")
    bridge_settled = extract_matching(s2_lines, "[AWG Bridge] Settled modded liquids cleanly before saving.")
    bridge_tiles = extract_matching(s2_lines, "[AWG Bridge] Modded tiles placed by mod:")
    bridge_chests = [l for l in s2_lines if "[AWG Bridge] Verified " in l and "valid chests" in l]
    bridge_tile_entities = [l for l in s2_lines if "[AWG Bridge] Verified " in l and "valid tile entities" in l]
    bridge_isolated = extract_matching(s2_lines, "[AWG Bridge] Isolated failure in pass ")
    bridge_relaxed = extract_matching(s2_lines, "[AWG Bridge] Relaxed StructureMap.CanPlace")

    s2_mod_audit = parse_mod_load_audit(s2_lines, s2_server_log_lines)
    s3_mod_audit = parse_mod_load_audit(s3_lines, s3_server_log_lines) if test_server_boot else None

    s2_loaded_100 = any("Loading world data: 100%" in l for l in s2_lines)
    s3_loaded_100 = (
        any("Loading world data: 100%" in l for l in s3_lines)
        or (
            any("[StatusText]: Loading world data" in l for l in s3_server_log_lines)
            and any("[Terraria]: Listening on port" in l for l in s3_server_log_lines)
        )
    ) if test_server_boot else False

    seed_match = next((m.group(1) for l in s2_lines if (m := re.search(r"Creating world - Seed:\s*([^,]+),", l))), "")
    nre_s2 = [l for l in s2_lines if "NullReferenceException" in l or "Object reference not set" in l]
    s2_save_errors = [
        l for l in (s2_lines + s2_server_log_lines)
        if re.search(r"(Failed to render post-mod map preview|WorldFile\.SaveWorld|SaveWorldData.*Exception|PostWorldGen.*Exception)", l)
    ]

    s3_world_errors: List[str] = []
    if test_server_boot:
        for l in s3_lines:
            if re.search(
                r"(Load failed|No backup found|Creating world - Seed:|Error loading world|"
                r"NullReferenceException|Object reference not set|EndOfStreamException|InvalidDataException)",
                l,
                re.IGNORECASE,
            ):
                s3_world_errors.append(l)

    per_mod_tiles = parse_per_mod_tiles(bridge_tiles[-1]) if bridge_tiles else {}
    total_modded_tiles = sum(per_mod_tiles.values())
    chest_stats = parse_chest_stats(bridge_chests[-1]) if bridge_chests else None
    genvars_parsed = parse_genvars(bridge_genvars[-1]) if bridge_genvars else None
    map_audit = inspect_map_png(modded_png, width, height, is_shattered=awg_overrides.get("shattered", "").lower() == "true")

    base_wld_bytes = base_wld.stat().st_size if base_wld.is_file() else 0
    final_wld_bytes = target_wld.stat().st_size if target_wld.is_file() else 0
    final_twld_bytes = target_twld.stat().st_size if target_twld.is_file() else 0

    failures: List[str] = []

    # --- Gate 1: Stage 2 Fatal & Mod Loading ---
    if s2_fatal:
        failures.append(f"Stage 2 fatal: {s2_fatal}")
    expected_s2_mods = len(selected_mod_names) + 1  # selected mods + PocketHosterAwgBridge
    if s2_mod_audit["disabled_mods"]:
        failures.append(f"Stage 2 mod(s) disabled/failed: {', '.join(s2_mod_audit['disabled_mods'])}")
    if s2_mod_audit["reload_cycles"] > 0:
        failures.append(f"Stage 2 triggered {s2_mod_audit['reload_cycles']} unexpected mod reload cycle(s)")
    if s2_mod_audit["finalized_count"] < expected_s2_mods:
        failures.append(
            f"Stage 2 only finalized {s2_mod_audit['finalized_count']}/{expected_s2_mods} expected mod(s) "
            f"(finalized: {', '.join(s2_mod_audit['finalized_mods']) or 'none'})"
        )
    if s2_mod_audit["skip_reasons"] and not s2_mod_audit["disabled_mods"]:
        failures.append(f"Stage 2 mod skip/dependency warning: {s2_mod_audit['skip_reasons'][0]}")

    # --- Gate 2: Stage 2 Full World Load & Finalization ---
    if not bridge_disabled_vanilla:
        failures.append("PocketHosterAwgBridge did not execute (no 'Disabled N vanilla passes' log)")
    if not s2_loaded_100:
        failures.append("Stage 2 never completed 'Loading world data: 100%' on Terra AWG base world")
    if not bridge_preworldgen:
        failures.append("Stage 2 did not re-run SystemLoader.PreWorldGen()")
    if not bridge_settled:
        failures.append("Stage 2 did not finish 'Settled modded liquids cleanly before saving.'")
    if bridge_isolated:
        failures.append(f"Stage 2 had {len(bridge_isolated)} isolated GenPass failure(s) (partial/broken biome pass): {bridge_isolated[0]}")
    if nre_s2:
        failures.append(f"Stage 2 had {len(nre_s2)} NullReferenceException(s)")
    if s2_save_errors:
        failures.append(f"Stage 2 save/render error: {s2_save_errors[0]}")

    # --- Gate 3: Output World & .twld Integrity ---
    if final_wld_bytes == 0:
        failures.append("Stage 2 did not produce a non-empty .wld file")
    elif base_wld_bytes > 0 and final_wld_bytes < int(base_wld_bytes * 0.65):
        failures.append(
            f"Final .wld shrank abnormally ({final_wld_bytes / 1048576:.2f} MB vs base {base_wld_bytes / 1048576:.2f} MB)"
        )
    if final_twld_bytes == 0:
        failures.append("Stage 2 did not produce a non-empty .twld modded world data file")

    # --- Gate 4: Chest Survival ---
    if chest_stats is None:
        failures.append("Stage 2 did not report chest integrity verification")
    else:
        valid_chests, pruned_chests, _pruned_signs = chest_stats
        total_chests = valid_chests + pruned_chests
        if valid_chests < 20:
            failures.append(f"Too few valid chests survived WorldGen ({valid_chests} valid, {pruned_chests} pruned)")
        elif total_chests > 0 and (pruned_chests / total_chests) > 0.45 and valid_chests < 250:
            failures.append(
                f"Excessive chest destruction: pruned {pruned_chests}/{total_chests} ({100.0 * pruned_chests / total_chests:.1f}%) chests (only {valid_chests} left)"
            )

    # --- Gate 5: GenVars Sanity ---
    if genvars_parsed is None:
        failures.append("Stage 2 did not log parseable Reconstructed GenVars")
    else:
        is_shattered = awg_overrides.get("shattered", "").lower() == "true"
        is_patches = awg_overrides.get("biomes", "").lower() == "patches"
        min_surf_floor = 50 if is_shattered else 80
        if genvars_parsed["surface_min"] < min_surf_floor or genvars_parsed["surface_max"] <= genvars_parsed["surface_min"]:
            failures.append(
                f"Suspicious GenVars surface bounds [{genvars_parsed['surface_min']}..{genvars_parsed['surface_max']}]"
            )
        if genvars_parsed["dungeon_x1"] <= genvars_parsed["dungeon_x0"]:
            failures.append("GenVars failed to detect Dungeon X span")
        if genvars_parsed["snow_x1"] <= genvars_parsed["snow_x0"]:
            failures.append("GenVars failed to detect Snow biome X span")
        if genvars_parsed["jungle_x1"] <= genvars_parsed["jungle_x0"]:
            failures.append("GenVars failed to detect Jungle biome X span")
        if not is_patches and not is_shattered and genvars_parsed["desert_w"] > int(width * 0.65):
            failures.append(
                f"GenVars desert width ({genvars_parsed['desert_w']}) exceeded 65% of world width ({width})"
            )

    # --- Gate 6: Biome Creation (Modded Tiles + Map PNG Integrity) ---
    expected_present = {
        m: EXPECTED_WORLDGEN_TILE_MODS[m]
        for m in selected_mod_names
        if m in EXPECTED_WORLDGEN_TILE_MODS
    }
    if expected_present and total_modded_tiles < 500:
        failures.append(f"Total modded tiles placed is too low ({total_modded_tiles}, expected >=500)")

    # Case-insensitive lookup for placed tile counts
    placed_lower = {k.lower(): (k, v) for k, v in per_mod_tiles.items()}
    missing_biome_mods = []
    for mod_name, min_tiles in expected_present.items():
        actual = placed_lower.get(mod_name.lower(), (mod_name, 0))[1]
        if actual < min_tiles:
            missing_biome_mods.append(f"{mod_name}={actual} (<{min_tiles})")
    if missing_biome_mods:
        failures.append(f"WorldGen content mod(s) failed to place expected biome/structure tiles: {', '.join(missing_biome_mods)}")

    if not map_audit["ok"]:
        failures.append(f"Map preview integrity check failed: {map_audit['error']}")

    # --- Gate 7: Stage 3 Normal Server Boot & Full World Load ---
    if test_server_boot:
        assert s3_mod_audit is not None
        if s3_fatal:
            failures.append(f"Stage 3 boot fatal: {s3_fatal}")
        if s3_mod_audit["disabled_mods"]:
            failures.append(f"Stage 3 mod(s) disabled/failed: {', '.join(s3_mod_audit['disabled_mods'])}")
        if s3_mod_audit["reload_cycles"] > 0:
            failures.append(f"Stage 3 triggered {s3_mod_audit['reload_cycles']} unexpected mod reload cycle(s)")
        if s3_mod_audit["finalized_count"] < len(selected_mod_names):
            failures.append(
                f"Stage 3 only finalized {s3_mod_audit['finalized_count']}/{len(selected_mod_names)} expected mod(s)"
            )
        if not s3_loaded_100:
            failures.append("Stage 3 normal server boot never completed 'Loading world data: 100%'")
        if s3_world_errors:
            failures.append(f"Stage 3 world load error: {s3_world_errors[0]}")
        if not (any(is_server_ready(l) for l in s3_lines) or any(is_server_ready(l) for l in s3_server_log_lines)):
            failures.append(f"Stage 3 normal server boot never reached 'Listening on port' (rc={s3_rc})")

    passed = not failures
    wld_mb = round(final_wld_bytes / 1048576.0, 2)
    twld_kb = final_twld_bytes // 1024
    png_kb = (modded_png.stat().st_size // 1024) if modded_png.is_file() else 0

    return {
        "case_name": preset_label,
        "world_size": world_size,
        "dimensions": f"{width}x{height}",
        "seed": seed_match,
        "awg_overrides": ",".join(f"{k}={v}" for k, v in awg_overrides.items()),
        "passed": passed,
        "mod_count": len(installed_mods),
        "mods": installed_mods,
        "s2_finalized_mods": s2_mod_audit["finalized_count"],
        "s2_expected_mods": expected_s2_mods,
        "s3_finalized_mods": s3_mod_audit["finalized_count"] if s3_mod_audit else 0,
        "s3_expected_mods": len(selected_mod_names) if test_server_boot else 0,
        "s2_loaded_100": s2_loaded_100,
        "s3_loaded_100": s3_loaded_100,
        "stage1_sec": round(s1_elapsed, 1),
        "stage2_sec": round(s2_elapsed, 1),
        "stage2_rc": s2_rc,
        "stage3_tested": bool(test_server_boot),
        "stage3_sec": round(s3_elapsed, 1),
        "stage3_rc": s3_rc,
        "wld_mb": wld_mb,
        "twld_kb": twld_kb,
        "modded_png_kb": png_kb,
        "total_modded_tiles": total_modded_tiles,
        "per_mod_tiles": per_mod_tiles,
        "chest_valid": chest_stats[0] if chest_stats else 0,
        "chest_pruned": chest_stats[1] if chest_stats else 0,
        "map_audit": map_audit,
        "bridge_vanilla_skip": bridge_disabled_vanilla[-1] if bridge_disabled_vanilla else "",
        "genvars": bridge_genvars[-1] if bridge_genvars else "",
        "modded_tiles": bridge_tiles[-1] if bridge_tiles else "",
        "chests": bridge_chests[-1] if bridge_chests else "",
        "tile_entities": bridge_tile_entities[-1] if bridge_tile_entities else "",
        "isolated_warnings": bridge_isolated[:10],
        "canplace_relaxations": bridge_relaxed[:10],
        "netcompat_redirects": netcompat_lines,
        "disabled_mods_s2": s2_mod_audit["disabled_mods"],
        "disabled_mods_s3": s3_mod_audit["disabled_mods"] if s3_mod_audit else [],
        "failures": failures,
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--case-name", default="")
    parser.add_argument("--preset", default="01-net10-compat")
    parser.add_argument("--workshop-ids", default="")
    parser.add_argument("--world-size", default="small", choices=list(WORLD_SIZES.keys()))
    parser.add_argument("--awg-overrides", default="")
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

    awg_overrides = parse_awg_overrides(args.awg_overrides)
    width, height, autocreate_code, stage2_timeout, stage3_timeout = WORLD_SIZES[args.world_size]
    difficulty_code = DIFFICULTY_CODES.get(awg_overrides.get("mode", "classic").lower(), 0)
    safe_case = re.sub(r"[^A-Za-z0-9_]+", "_", preset_label).strip("_") or "CI_AWG_Test"
    world_name = f"CI_{safe_case}"[:32]

    installed_mods = download_workshop_mods(
        workshop_ids=workshop_ids,
        steamcmd_bin=Path(args.steamcmd),
        cache_dir=Path(args.mod_cache_dir),
        mods_dir=mods_dir,
        case_key=preset_label,
    )
    selected_mod_names = [m["name"] for m in installed_mods]

    base_wld, base_png, s1_elapsed = run_stage1_terra_awg(
        terra_awg_dir=Path(args.terra_awg_dir),
        stage_dir=stage1_dir,
        width=width,
        height=height,
        world_name=world_name,
        awg_overrides=awg_overrides,
        log_path=out_dir / "stage1-awg.log",
    )
    if base_png and base_png.is_file():
        shutil.copy2(base_png, out_dir / "base-preview.png")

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
            f"difficulty={difficulty_code}",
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
    s2_server_log_lines: List[str] = []
    if tml_server_log.is_file():
        shutil.copy2(tml_server_log, out_dir / "stage2-tml-server.log")
        s2_server_log_lines = tml_server_log.read_text(encoding="utf-8", errors="replace").splitlines()

    if bridge_dest.exists():
        bridge_dest.unlink()
    write_enabled_json(mods_dir, selected_mod_names)

    s3_rc = None
    s3_lines: List[str] = []
    s3_server_log_lines: List[str] = []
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
            s3_server_log_lines = tml_server_log.read_text(encoding="utf-8", errors="replace").splitlines()

    if target_wld.is_file():
        shutil.copy2(target_wld, out_dir / target_wld.name)
    if target_twld.is_file():
        shutil.copy2(target_twld, out_dir / target_twld.name)

    summary_data = evaluate_run(
        preset_label=preset_label,
        world_size=args.world_size,
        width=width,
        height=height,
        awg_overrides=awg_overrides,
        installed_mods=installed_mods,
        base_wld=base_wld,
        target_wld=target_wld,
        target_twld=target_twld,
        modded_png=modded_png,
        s1_elapsed=s1_elapsed,
        s2_elapsed=s2_elapsed,
        s2_rc=s2_rc,
        s2_lines=s2_lines,
        s2_server_log_lines=s2_server_log_lines,
        s2_fatal=s2_fatal,
        test_server_boot=bool(args.test_server_boot),
        s3_elapsed=s3_elapsed,
        s3_rc=s3_rc,
        s3_lines=s3_lines,
        s3_server_log_lines=s3_server_log_lines,
        s3_fatal=s3_fatal,
    )
    (out_dir / "summary.json").write_text(json.dumps(summary_data, indent=2) + "\n", encoding="utf-8")

    passed = summary_data["passed"]
    map_audit = summary_data["map_audit"]
    map_note = (
        f"`{map_audit['width']}x{map_audit['height']}` ({map_audit['underground_solid_pct']}% UG solid, {map_audit['distinct_colors']} colors)"
        if map_audit["ok"]
        else f"FAILED ({map_audit['error']})"
    )

    summary_lines = [
        f"## AWG + Mod WorldGen CI Emulation: `{preset_label}` ({'PASSED' if passed else 'FAILED'})",
        "",
        f"- **World Size:** `{args.world_size}` (`{width}x{height}`)" + (f" · **AWG Overrides:** `{args.awg_overrides}`" if args.awg_overrides else ""),
        f"- **Timings:** Stage 1 `{s1_elapsed:.1f}s` | Stage 2 `{s2_elapsed:.1f}s` (rc `{s2_rc}`) | Stage 3 Boot `{s3_elapsed:.1f}s` (rc `{s3_rc}`)",
        f"- **Strict Checks:** Mods S2 `{summary_data['s2_finalized_mods']}/{summary_data['s2_expected_mods']}` · S3 `{summary_data['s3_finalized_mods']}/{summary_data['s3_expected_mods']}` · World Load S2=`{summary_data['s2_loaded_100']}` / S3=`{summary_data['s3_loaded_100']}` · Chests `{summary_data['chest_valid']}` valid (`{summary_data['chest_pruned']}` pruned) · Map {map_note}",
        f"- **Output World:** `{target_wld.name}` ({summary_data['wld_mb']:.2f} MB) + `.twld` ({summary_data['twld_kb']} KB) | Preview: `modded-preview.png` ({summary_data['modded_png_kb']} KB)",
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
    for label, val in [
        ("Bridge Vanilla Skip", [summary_data["bridge_vanilla_skip"]] if summary_data["bridge_vanilla_skip"] else []),
        ("Reconstructed GenVars", [summary_data["genvars"]] if summary_data["genvars"] else []),
        ("Modded Tiles Placed", [summary_data["modded_tiles"]] if summary_data["modded_tiles"] else []),
        ("Chest Integrity", [summary_data["chests"]] if summary_data["chests"] else []),
        ("Tile Entities", [summary_data["tile_entities"]] if summary_data.get("tile_entities") else []),
        ("Isolated Pass Failures", summary_data["isolated_warnings"][:5]),
        ("NetCompat Redirects", summary_data["netcompat_redirects"]),
    ]:
        if val:
            summary_lines.append(f"- **{label}:**")
            for item in val:
                summary_lines.append(f"  - `{item}`")

    if summary_data["failures"]:
        summary_lines += ["", "### Failures"]
        for f in summary_data["failures"]:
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

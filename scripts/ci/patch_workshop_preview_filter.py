#!/usr/bin/env python3
"""
Universally patches tML-Pocket-Hoster's Workshop downloaders (C# WorkshopService,
Android WorkshopContentInstaller, Desktop DesktopWorkshopBridge) so they skip
tModLoader 1.4.5 preview (9999.0 / >=9000 / 1.4.5) .tmod builds whenever a stable
1.4.4.9 (<= 2026.x) .tmod exists in the same Steam Workshop depot.
"""

from pathlib import Path
import sys


def patch_workshop_service(repo: Path) -> bool:
    p = repo / "workshop-bridge" / "WorkshopService.cs"
    if not p.is_file():
        print(f"Skip (not found): {p}")
        return False
    txt = p.read_text(encoding="utf-8")
    if "IsPreviewOrFutureTmod" in txt:
        print(f"Already patched: {p}")
        return False

    old = """        var best = tmods
            .OrderByDescending(f => ExtractVersionTuple(f.FileName), VersionTupleComparer.Instance)
            .ThenByDescending(f => f.TotalSize)
            .First();"""

    new = """        // Avoid unreleased tML 1.4.5 preview folders (e.g. 9999.0/, 1.4.5/) when a stable 1.4.4 .tmod exists
        var stableTmods = tmods
            .Where(f => !IsPreviewOrFutureTmod(f.FileName, ExtractVersionTuple(f.FileName)))
            .ToArray();
        var pool = stableTmods.Length > 0 ? stableTmods : tmods;
        var best = pool
            .OrderByDescending(f => ExtractVersionTuple(f.FileName), VersionTupleComparer.Instance)
            .ThenByDescending(f => f.TotalSize)
            .First();"""

    helper_anchor = "    private static int[] ExtractVersionTuple(string rawPath)"
    helper_def = """    private static bool IsPreviewOrFutureTmod(string rawPath, int[] versionTuple)
    {
        if (versionTuple.Length > 0 && versionTuple[0] >= 9000)
            return true;
        var norm = "/" + rawPath.Replace('\\\\', '/').TrimStart('/').ToLowerInvariant();
        return norm.Contains("/9999.") || norm.Contains("/1.4.5") || norm.Contains("/preview");
    }

    private static int[] ExtractVersionTuple(string rawPath)"""

    if old not in txt or helper_anchor not in txt:
        print(f"Warning: expected anchor not found in {p}")
        return False

    txt = txt.replace(old, new, 1).replace(helper_anchor, helper_def, 1)
    p.write_text(txt, encoding="utf-8")
    print(f"Patched: {p}")
    return True


def patch_android_installer(repo: Path) -> bool:
    p = repo / "app" / "src" / "main" / "java" / "com" / "tml" / "pockethoster" / "runtime" / "WorkshopContentInstaller.kt"
    if not p.is_file():
        print(f"Skip (not found): {p}")
        return False
    txt = p.read_text(encoding="utf-8")
    if "isPreviewLoaderVersion" in txt:
        print(f"Already patched: {p}")
        return False

    old = """        return candidates
            .sortedWith(compareByDescending<Pair<TmodMetadata, File>> { versionTuple(it.first.loaderVersion) })
            .first().second"""

    new = """        val stable = candidates.filterNot { isPreviewLoaderVersion(it.first.loaderVersion, it.second.path) }
        val pool = stable.ifEmpty { candidates }
        return pool
            .sortedWith(compareByDescending<Pair<TmodMetadata, File>> { versionTuple(it.first.loaderVersion) })
            .first().second"""

    helper_anchor = "    private fun versionTuple(ver: String): String ="
    helper_def = """    private fun isPreviewLoaderVersion(loaderVersion: String, path: String): Boolean {
        val major = loaderVersion.split('.').firstOrNull()?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        if (major >= 9000) return true
        val norm = "/" + path.replace('\\\\', '/').lowercase()
        return norm.contains("/9999.") || norm.contains("/1.4.5") || norm.contains("/preview")
    }

    private fun versionTuple(ver: String): String ="""

    if old not in txt or helper_anchor not in txt:
        print(f"Warning: expected anchor not found in {p}")
        return False

    txt = txt.replace(old, new, 1).replace(helper_anchor, helper_def, 1)
    p.write_text(txt, encoding="utf-8")
    print(f"Patched: {p}")
    return True


def patch_desktop_bridge(repo: Path) -> bool:
    p = repo / "desktopApp" / "src" / "main" / "kotlin" / "com" / "tml" / "pockethoster" / "desktop" / "mods" / "DesktopWorkshopBridge.kt"
    if not p.is_file():
        print(f"Skip (not found): {p}")
        return False
    txt = p.read_text(encoding="utf-8")
    if "isPreviewTmodPath" in txt:
        print(f"Already patched: {p}")
        return False

    old = """        // Prefer the highest numeric version folder (e.g. 2026.10 > 2026.9) when a mod ships multi-version folders
        return tmods.maxWithOrNull("""

    new = """        // Skip unreleased tML 1.4.5 preview folders (9999.0/, 1.4.5/) when a stable 1.4.4 .tmod exists
        fun isPreviewTmodPath(file: File): Boolean {
            val norm = "/" + file.path.replace('\\\\', '/').lowercase()
            return norm.contains("/9999.") || norm.contains("/1.4.5") || norm.contains("/preview")
        }
        val pool = tmods.filterNot(::isPreviewTmodPath).ifEmpty { tmods }
        // Prefer the highest numeric version folder (e.g. 2026.10 > 2026.9) when a mod ships multi-version folders
        return pool.maxWithOrNull("""

    if old not in txt:
        print(f"Warning: expected anchor not found in {p}")
        return False

    txt = txt.replace(old, new, 1)
    p.write_text(txt, encoding="utf-8")
    print(f"Patched: {p}")
    return True


def main() -> int:
    repo = Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
    patch_workshop_service(repo)
    patch_android_installer(repo)
    patch_desktop_bridge(repo)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

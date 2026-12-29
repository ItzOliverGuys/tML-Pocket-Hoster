using System;
using System.Collections.Concurrent;
using System.Reflection;
using System.Runtime.Loader;

/// <summary>
/// Lightweight DOTNET_STARTUP_HOOKS shim loaded by CoreCLR before tModLoader.dll Main().
///
/// Handles two common cross-version incompatibilities when mods compiled for newer tModLoader
/// / .NET 9-10 previews load on tModLoader's .NET 8 runtime:
/// 1. Higher-major BCL references (e.g. System.Runtime, Version=10.0.0.0 -> runtime .NET 8.0).
/// 2. Higher-version host/tModLoader dependency references (e.g. log4net, Version=3.3.0.0 ->
///    already-loaded host log4net, Version=2.0.8.0 in AssemblyLoadContext.Default).
///
/// Mod assemblies live in isolated ModLoadContexts (never in AssemblyLoadContext.Default), so
/// non-BCL redirects strictly target tModLoader host assemblies and never cross-wire mods.
/// </summary>
internal static class StartupHook
{
    [ThreadStatic]
    private static bool _resolving;

    private static int _initialized;
    private static readonly ConcurrentDictionary<string, byte> Announced = new(StringComparer.OrdinalIgnoreCase);

    public static void Initialize()
    {
        if (System.Threading.Interlocked.Exchange(ref _initialized, 1) != 0)
            return;

        try
        {
            AssemblyLoadContext.Default.Resolving += OnDefaultResolving;
            AppDomain.CurrentDomain.AssemblyResolve += OnDomainAssemblyResolve;
        }
        catch
        {
            // StartupHook must never crash process startup.
        }
    }

    private static Assembly OnDefaultResolving(AssemblyLoadContext alc, AssemblyName requested)
    {
        return TryResolveCompat(alc ?? AssemblyLoadContext.Default, requested);
    }

    private static Assembly OnDomainAssemblyResolve(object sender, ResolveEventArgs args)
    {
        if (string.IsNullOrEmpty(args?.Name))
            return null;
        try
        {
            return TryResolveCompat(AssemblyLoadContext.Default, new AssemblyName(args.Name));
        }
        catch
        {
            return null;
        }
    }

    private static Assembly TryResolveCompat(AssemblyLoadContext alc, AssemblyName requested)
    {
        if (_resolving || requested == null || string.IsNullOrEmpty(requested.Name))
            return null;

        string simpleName = requested.Name;
        Version reqVer = requested.Version;

        // 1. Check assemblies already loaded in AssemblyLoadContext.Default (host & tML libraries
        //    such as log4net, Newtonsoft.Json, ReLogic, FNA, MonoMod.*, etc.).
        if (reqVer != null)
        {
            Assembly loadedHost = FindLoadedDefaultAssembly(simpleName);
            if (loadedHost != null)
            {
                Version loadedVer = loadedHost.GetName().Version;
                if (loadedVer == null || loadedVer != reqVer)
                {
                    AnnounceOnce(simpleName, reqVer, loadedVer);
                    return loadedHost;
                }
            }
        }

        // 2. Redirect higher-major BCL assemblies (e.g. System.Runtime v10.0.0.0 -> .NET 8)
        //    or known tModLoader host assemblies requested at a mismatched version.
        bool isHigherBcl = reqVer != null && reqVer.Major > Environment.Version.Major && IsBclAssembly(simpleName);
        bool isKnownHost = reqVer != null && IsKnownHostAssembly(simpleName);
        if (!isHigherBcl && !isKnownHost)
            return null;

        _resolving = true;
        try
        {
            Assembly resolved = alc.LoadFromAssemblyName(new AssemblyName(simpleName));
            if (resolved != null)
            {
                AnnounceOnce(simpleName, reqVer, resolved.GetName().Version);
            }
            return resolved;
        }
        catch
        {
            return null;
        }
        finally
        {
            _resolving = false;
        }
    }

    private static Assembly FindLoadedDefaultAssembly(string simpleName)
    {
        try
        {
            foreach (Assembly asm in AssemblyLoadContext.Default.Assemblies)
            {
                if (asm == null || asm.IsDynamic)
                    continue;
                string name = asm.GetName().Name;
                if (string.Equals(name, simpleName, StringComparison.OrdinalIgnoreCase))
                    return asm;
            }
        }
        catch
        {
        }
        return null;
    }

    private static void AnnounceOnce(string simpleName, Version reqVer, Version resolvedVer)
    {
        string key = $"{simpleName}:{reqVer}";
        if (Announced.TryAdd(key, 0))
        {
            string target = resolvedVer != null
                ? $"v{resolvedVer}"
                : $"runtime .NET {Environment.Version.Major}.{Environment.Version.Minor}";
            Console.WriteLine($"[PocketHoster.NetCompat] Redirected {simpleName} v{reqVer} -> {target}");
        }
    }

    private static bool IsBclAssembly(string name)
    {
        return name.Equals("System.Runtime", StringComparison.OrdinalIgnoreCase)
            || name.Equals("System.Private.CoreLib", StringComparison.OrdinalIgnoreCase)
            || name.Equals("netstandard", StringComparison.OrdinalIgnoreCase)
            || name.Equals("mscorlib", StringComparison.OrdinalIgnoreCase)
            || name.StartsWith("System.", StringComparison.OrdinalIgnoreCase)
            || name.Equals("Microsoft.CSharp", StringComparison.OrdinalIgnoreCase)
            || name.Equals("Microsoft.VisualBasic", StringComparison.OrdinalIgnoreCase)
            || name.StartsWith("Microsoft.VisualBasic.", StringComparison.OrdinalIgnoreCase);
    }

    private static bool IsKnownHostAssembly(string name)
    {
        return name.Equals("log4net", StringComparison.OrdinalIgnoreCase)
            || name.Equals("Newtonsoft.Json", StringComparison.OrdinalIgnoreCase)
            || name.Equals("ReLogic", StringComparison.OrdinalIgnoreCase)
            || name.Equals("FNA", StringComparison.OrdinalIgnoreCase)
            || name.Equals("TerrariaHooks", StringComparison.OrdinalIgnoreCase)
            || name.Equals("Ionic.Zip.Reduced", StringComparison.OrdinalIgnoreCase)
            || name.Equals("MP3Sharp", StringComparison.OrdinalIgnoreCase)
            || name.Equals("NVorbis", StringComparison.OrdinalIgnoreCase)
            || name.Equals("StbImageSharp", StringComparison.OrdinalIgnoreCase)
            || name.Equals("Steamworks.NET", StringComparison.OrdinalIgnoreCase)
            || name.StartsWith("MonoMod.", StringComparison.OrdinalIgnoreCase);
    }
}

using System;
using System.Collections.Concurrent;
using System.IO;
using System.Reflection;
using System.Runtime.Loader;

/// <summary>
/// Lightweight DOTNET_STARTUP_HOOKS shim loaded by CoreCLR before tModLoader.dll Main().
///
/// Universally resolves cross-version runtime & host mismatches when mods built against newer
/// .NET 9/10 / C# 13-14 / tModLoader preview SDKs run on tModLoader's .NET 8 runtime:
/// 1. `System.Runtime` v9/v10+: loads `PocketHoster.Net10Runtime.dll` (a full TypeForwardedTo
///    facade to .NET 8's implementation assemblies PLUS polyfills for C# 13/14 / .NET 9-10
///    types such as ExtensionMarkerAttribute, OverloadResolutionPriorityAttribute,
///    ParamCollectionAttribute, UnsafeAccessorTypeAttribute, and System.Threading.Lock) into
///    a private AssemblyLoadContext with a real on-disk Location for MetadataLoadContext.
/// 2. Other higher-major BCL assemblies (`System.*`, `Microsoft.CSharp`, etc.): redirects to
///    the running .NET 8 runtime's BCL assembly of the same simple name.
/// 3. Host / tModLoader assemblies (`log4net`, `Newtonsoft.Json`, `ReLogic`, `FNA`, `MonoMod.*`,
///    etc.): redirects mismatched versions to the already-loaded host assembly in Default ALC.
/// </summary>
internal static class StartupHook
{
    private const string Net10RuntimeFileName = "PocketHoster.Net10Runtime.dll";

    [ThreadStatic]
    private static bool _resolving;

    private static int _initialized;
    private static readonly object FacadeLock = new();
    private static bool _facadeAttempted;
    private static Assembly _net10RuntimeFacade;
    private static Net10FacadeLoadContext _facadeAlc;
    private static readonly ConcurrentDictionary<string, byte> Announced = new(StringComparer.OrdinalIgnoreCase);

    private sealed class Net10FacadeLoadContext : AssemblyLoadContext
    {
        public Net10FacadeLoadContext() : base("PocketHoster.Net10Facade", isCollectible: false)
        {
        }

        protected override Assembly Load(AssemblyName assemblyName)
        {
            // Delegate every TypeForwardedTo target (System.Private.CoreLib, etc.) directly to
            // Default ALC so all runtime types keep 100% identity equality with .NET 8 & tML.
            return null;
        }
    }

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

        // 1. For System.Runtime v9/v10+ (higher major than running .NET 8), serve our dedicated
        //    Net10Runtime facade FIRST so C# 13/14 types like ExtensionMarkerAttribute resolve
        //    without throwing TypeLoadException on .NET 8's System.Runtime.dll.
        if (reqVer != null &&
            reqVer.Major > Environment.Version.Major &&
            simpleName.Equals("System.Runtime", StringComparison.OrdinalIgnoreCase))
        {
            Assembly facade = GetOrLoadNet10Facade();
            if (facade != null)
            {
                AnnounceOnce(simpleName, reqVer, "Net10Facade v10.0.0.0");
                return facade;
            }
        }

        // 2. Check assemblies already loaded in AssemblyLoadContext.Default (host & tML libraries
        //    such as log4net, Newtonsoft.Json, ReLogic, FNA, MonoMod.*, and .NET 8 BCL).
        if (reqVer != null)
        {
            Assembly loadedHost = FindLoadedDefaultAssembly(simpleName);
            if (loadedHost != null)
            {
                Version loadedVer = loadedHost.GetName().Version;
                if (loadedVer == null || loadedVer != reqVer)
                {
                    AnnounceOnce(simpleName, reqVer, loadedVer != null ? $"v{loadedVer}" : "loaded host");
                    return loadedHost;
                }
            }
        }

        // 3. Redirect other higher-major BCL assemblies or known tModLoader host assemblies.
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
                Version resolvedVer = resolved.GetName().Version;
                AnnounceOnce(simpleName, reqVer, resolvedVer != null ? $"v{resolvedVer}" : $"runtime .NET {Environment.Version.Major}.{Environment.Version.Minor}");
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

    private static Assembly GetOrLoadNet10Facade()
    {
        if (_facadeAttempted)
            return _net10RuntimeFacade;

        lock (FacadeLock)
        {
            if (_facadeAttempted)
                return _net10RuntimeFacade;
            _facadeAttempted = true;

            try
            {
                string hookLoc = typeof(StartupHook).Assembly.Location;
                if (string.IsNullOrEmpty(hookLoc))
                    return null;
                string dir = Path.GetDirectoryName(hookLoc);
                if (string.IsNullOrEmpty(dir))
                    return null;
                string facadePath = Path.Combine(dir, Net10RuntimeFileName);
                if (!File.Exists(facadePath))
                    return null;

                _facadeAlc = new Net10FacadeLoadContext();
                _net10RuntimeFacade = _facadeAlc.LoadFromAssemblyPath(facadePath);
            }
            catch
            {
                _net10RuntimeFacade = null;
            }
            return _net10RuntimeFacade;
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

    private static void AnnounceOnce(string simpleName, Version reqVer, string targetLabel)
    {
        string key = $"{simpleName}:{reqVer}";
        if (Announced.TryAdd(key, 0))
        {
            Console.WriteLine($"[PocketHoster.NetCompat] Redirected {simpleName} v{reqVer} -> {targetLabel}");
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

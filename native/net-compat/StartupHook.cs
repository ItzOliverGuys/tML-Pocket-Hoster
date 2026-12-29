using System;
using System.Reflection;
using System.Runtime.Loader;

/// <summary>
/// Lightweight DOTNET_STARTUP_HOOKS shim loaded by CoreCLR before tModLoader.dll Main().
///
/// Some tModLoader mods (e.g. ParticleLibrary v3.3+, BunnyShine v0.5+) are compiled against
/// .NET 9/10 reference assemblies (such as System.Runtime, Version=10.0.0.0) while running
/// on tModLoader's .NET 8 runtime. CoreCLR rejects higher-major-version BCL requests inside
/// AssemblyLoadContext.Default.LoadFromAssemblyName and MetadataLoadContext unless resolved.
///
/// This hook intercepts higher-major BCL assembly requests and binds them cleanly to the
/// running .NET 8 runtime's own BCL assembly of the same simple name.
/// </summary>
internal static class StartupHook
{
    [ThreadStatic]
    private static bool _resolving;

    private static int _initialized;
    private static int _announced;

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
        return TryResolveHigherBcl(alc ?? AssemblyLoadContext.Default, requested);
    }

    private static Assembly OnDomainAssemblyResolve(object sender, ResolveEventArgs args)
    {
        if (string.IsNullOrEmpty(args?.Name))
            return null;
        try
        {
            return TryResolveHigherBcl(AssemblyLoadContext.Default, new AssemblyName(args.Name));
        }
        catch
        {
            return null;
        }
    }

    private static Assembly TryResolveHigherBcl(AssemblyLoadContext alc, AssemblyName requested)
    {
        if (_resolving || requested == null || string.IsNullOrEmpty(requested.Name))
            return null;

        Version reqVer = requested.Version;
        if (reqVer == null || reqVer.Major <= Environment.Version.Major)
            return null;

        if (!IsBclAssembly(requested.Name))
            return null;

        _resolving = true;
        try
        {
            Assembly resolved = alc.LoadFromAssemblyName(new AssemblyName(requested.Name));
            if (resolved != null && System.Threading.Interlocked.Exchange(ref _announced, 1) == 0)
            {
                Console.WriteLine(
                    $"[PocketHoster.NetCompat] Redirected {requested.Name} v{reqVer} -> runtime .NET {Environment.Version.Major}.{Environment.Version.Minor}");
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
}

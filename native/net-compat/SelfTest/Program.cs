using System;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Runtime.Loader;

internal static class Program
{
    private sealed class ModLikeLoadContext : AssemblyLoadContext
    {
        public ModLikeLoadContext() : base("DummyModAlc", isCollectible: true) { }
        protected override Assembly Load(AssemblyName assemblyName) => null;
    }

    private static int Main(string[] args)
    {
        if (args.Length < 1 || !File.Exists(args[0]))
        {
            Console.Error.WriteLine("Usage: SelfTest <DummyNet10Mod.dll>");
            return 2;
        }

        // 1. Verify Default ALC resolves System.Runtime v10.0.0.0 to an on-disk assembly (required by tML MetadataLoadContext)
        Assembly resolvedRuntime = AssemblyLoadContext.Default.LoadFromAssemblyName(
            new AssemblyName("System.Runtime, Version=10.0.0.0, Culture=neutral, PublicKeyToken=b03f5f7f11d50a3a"));
        if (resolvedRuntime == null || string.IsNullOrEmpty(resolvedRuntime.Location) || !File.Exists(resolvedRuntime.Location))
            throw new Exception("Resolved System.Runtime v10 facade has no on-disk Location!");
        if (resolvedRuntime.GetType("System.Runtime.CompilerServices.ExtensionMarkerAttribute") == null)
            throw new Exception("ExtensionMarkerAttribute missing from resolved System.Runtime v10 facade!");
        if (resolvedRuntime.GetType("System.Runtime.CompilerServices.ParamCollectionAttribute") == null)
            throw new Exception("ParamCollectionAttribute missing from resolved System.Runtime v10 facade!");
        if (resolvedRuntime.GetType("System.Threading.Lock") == null)
            throw new Exception("System.Threading.Lock missing from resolved System.Runtime v10 facade!");
        if (resolvedRuntime.GetType("System.Span`1") == null)
            throw new Exception("System.Span`1 missing from resolved System.Runtime v10 facade!");
        if (resolvedRuntime.GetType("System.ReadOnlySpan`1") == null)
            throw new Exception("System.ReadOnlySpan`1 missing from resolved System.Runtime v10 facade!");

        // 2. Load DummyNet10Mod in a separate Mod-like ALC and exercise reflection + execution
        var modAlc = new ModLikeLoadContext();
        Assembly modAsm = modAlc.LoadFromAssemblyPath(Path.GetFullPath(args[0]));
        Type sampleType = modAsm.GetType("DummyNet10Mod.SampleNet10Type", throwOnError: true);

        MethodInfo runCheck = sampleType.GetMethod("RunCheck", BindingFlags.Public | BindingFlags.Static)
            ?? throw new Exception("RunCheck method not found!");

        // Mirrors Terraria.ModLoader.PreJITFilter.ShouldJIT calling GetCustomAttributes on every member!
        object[] methodAttrs = runCheck.GetCustomAttributes(inherit: false);
        if (!methodAttrs.Any(a => a.GetType().FullName == "System.Runtime.CompilerServices.OverloadResolutionPriorityAttribute"))
            throw new Exception("OverloadResolutionPriorityAttribute did not materialize via GetCustomAttributes!");

        if (runCheck.ReturnType != typeof(string))
            throw new Exception($"Type identity mismatch: expected {typeof(string).AssemblyQualifiedName}, got {runCheck.ReturnType.AssemblyQualifiedName}");

        object result = runCheck.Invoke(null, new object[] { new[] { 10, 20, 30 } });
        if (!Equals(result, "ok:3:ExtensionMarkerAttribute"))
            throw new Exception($"Unexpected RunCheck result: {result}");

        Console.WriteLine($"[NetCompat SelfTest] PASSED! Facade={resolvedRuntime.Location}, ReturnTypeIdentity=OK, ExtensionMarker=OK, Lock=OK");
        return 0;
    }
}

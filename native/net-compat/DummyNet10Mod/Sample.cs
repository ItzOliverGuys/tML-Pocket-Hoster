using System;
using System.Collections.Generic;
using System.Runtime.CompilerServices;
using System.Threading;

namespace DummyNet10Mod
{
    public static class SampleNet10Type
    {
        private static readonly Lock Gate = new Lock();

        [OverloadResolutionPriority(1)]
        public static string RunCheck(params int[] values)
        {
            // Emit real IL TypeRefs to System.Runtime v10.0.0.0 compiler types
            // (exercises the exact System.ModuleHandle.ResolveType path used by tML PreJITFilter).
            Type extAttrType = typeof(ExtensionMarkerAttribute);
            Type paramAttrType = typeof(ParamCollectionAttribute);
            object extAttr = Activator.CreateInstance(extAttrType, new object[] { "CSharp14ExtensionBlock" });
            object paramAttr = Activator.CreateInstance(paramAttrType);
            if (extAttr == null || paramAttr == null)
                throw new InvalidOperationException("Failed to instantiate .NET 10 polyfill attributes");

            using (Gate.EnterScope())
            {
                var list = new List<int>(values);
                return "ok:" + list.Count + ":" + extAttrType.Name;
            }
        }
    }
}

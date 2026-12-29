using System;
using System.Collections.Generic;
using System.Runtime.CompilerServices;
using System.Threading;

namespace DummyNet10Mod
{
    [ExtensionMarker("CSharp14ExtensionBlock")]
    public static class SampleNet10Type
    {
        private static readonly Lock Gate = new Lock();

        [OverloadResolutionPriority(1)]
        public static string RunCheck([ParamCollection] params int[] values)
        {
            using (Gate.EnterScope())
            {
                var list = new List<int>(values);
                return "ok:" + list.Count;
            }
        }
    }
}

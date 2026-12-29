using System;
using System.Reflection;
using System.Threading;

[assembly: AssemblyVersion("10.0.0.0")]
[assembly: AssemblyFileVersion("10.0.0.0")]
[assembly: AssemblyInformationalVersion("10.0.0-pockethoster-compat")]

namespace System.Runtime.CompilerServices
{
    /// <summary>C# 14 / .NET 10 compiler-generated attribute for extension member blocks.</summary>
    [AttributeUsage(
        AttributeTargets.Class | AttributeTargets.Struct | AttributeTargets.Enum |
        AttributeTargets.Method | AttributeTargets.Property | AttributeTargets.Field |
        AttributeTargets.Event | AttributeTargets.Interface | AttributeTargets.Delegate,
        Inherited = false)]
    public sealed class ExtensionMarkerAttribute : Attribute
    {
        public ExtensionMarkerAttribute(string name)
        {
            Name = name;
        }

        public string Name { get; }
    }

    /// <summary>C# 13 / .NET 9 overload resolution priority attribute.</summary>
    [AttributeUsage(AttributeTargets.Method | AttributeTargets.Constructor | AttributeTargets.Property, AllowMultiple = false, Inherited = false)]
    public sealed class OverloadResolutionPriorityAttribute : Attribute
    {
        public OverloadResolutionPriorityAttribute(int priority)
        {
            Priority = priority;
        }

        public int Priority { get; }
    }

    /// <summary>C# 13 / .NET 9 params collection parameter attribute.</summary>
    [AttributeUsage(AttributeTargets.Parameter, Inherited = true, AllowMultiple = false)]
    public sealed class ParamCollectionAttribute : Attribute
    {
    }

    /// <summary>.NET 10 UnsafeAccessor generic/type parameter attribute.</summary>
    [AttributeUsage(AttributeTargets.Parameter | AttributeTargets.ReturnValue, AllowMultiple = false, Inherited = false)]
    public sealed class UnsafeAccessorTypeAttribute : Attribute
    {
        public UnsafeAccessorTypeAttribute(string typeName)
        {
            TypeName = typeName;
        }

        public string TypeName { get; }
    }
}

namespace System.Diagnostics.CodeAnalysis
{
    /// <summary>.NET 9 trimmer feature guard attribute.</summary>
    [AttributeUsage(AttributeTargets.Property, Inherited = false, AllowMultiple = true)]
    public sealed class FeatureGuardAttribute : Attribute
    {
        public FeatureGuardAttribute(Type featureType)
        {
            FeatureType = featureType;
        }

        public Type FeatureType { get; }
    }

    /// <summary>.NET 9 feature switch definition attribute.</summary>
    [AttributeUsage(AttributeTargets.Property, Inherited = false, AllowMultiple = false)]
    public sealed class FeatureSwitchDefinitionAttribute : Attribute
    {
        public FeatureSwitchDefinitionAttribute(string switchName)
        {
            SwitchName = switchName;
        }

        public string SwitchName { get; }
    }
}

namespace System.Threading
{
    /// <summary>
    /// .NET 9+ System.Threading.Lock polyfill backed by Monitor so C# 13/14 mods using
    /// `new Lock()` / `lock (myLock)` run safely on .NET 8.
    /// </summary>
    public sealed class Lock
    {
        public bool IsHeldByCurrentThread => Monitor.IsEntered(this);

        public void Enter() => Monitor.Enter(this);

        public bool TryEnter() => Monitor.TryEnter(this);

        public bool TryEnter(int millisecondsTimeout) => Monitor.TryEnter(this, millisecondsTimeout);

        public bool TryEnter(TimeSpan timeout) => Monitor.TryEnter(this, timeout);

        public void Exit() => Monitor.Exit(this);

        public Scope EnterScope()
        {
            Monitor.Enter(this);
            return new Scope(this);
        }

        public ref struct Scope
        {
            private Lock _lock;

            internal Scope(Lock l)
            {
                _lock = l;
            }

            public void Dispose()
            {
                Lock l = _lock;
                if (l != null)
                {
                    _lock = null;
                    l.Exit();
                }
            }
        }
    }
}

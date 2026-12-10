# Preserve Firebase/ML Kit ComponentRegistrar constructors & methods under R8 full mode
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
    java.util.List getComponents();
}

-keepclassmembers,allowoptimization,allowobfuscation public class com.google.mlkit.common.** {
    public <init>(...);
}

-keepclassmembers,allowoptimization,allowobfuscation public class com.google.mlkit.vision.** {
    public <init>(...);
}

-keepclassmembers,allowoptimization,allowobfuscation public class com.google.firebase.components.** {
    public <init>(...);
}

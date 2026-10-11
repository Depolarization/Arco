# Arco R8 规则（release 开启混淆 + 裁剪；2026-10-11 启用，用户裁决：小圈子 200-300 人 + 云端隐私数据，须提高逆向门槛）
#
# 🔴 原则：每加一条 keep 都在削弱混淆效果，**只加必需的**（反射 / 序列化 / 框架按类名实例化的入口）。
# 🔴 已知边界：R8 **不改字符串常量** ⇒ Supabase 端点与 publishable key 在 DEX 里仍是明文。
#    publishable key 是**公开键**（前端可分发、RLS 照样生效），混淆**不是**保密手段：
#    真正的边界 = Edge Function 校验扫码凭据后才签 ES256 JWT + 全表 RLS。见规格 §3.1 / §4.2 的风险登记。

# ── 属性保留 ──────────────────────────────────────────────
# 保留注解（kotlinx.serialization / Room / 协程依赖）；保留签名（泛型 KSerializer 解析需要）。
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault
# 保留行号与源文件名，便于用 mapping.txt 反解崩溃堆栈；文件名统一替换掉真实名。
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ── Kotlin 运行时 / 元数据 ────────────────────────────────
# Kotlin 元数据被反射读取（默认参数、协程、data class 等），必须保留。
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**
-dontwarn org.jetbrains.annotations.**
# when 表达式生成的映射表由反射读取。
-keepclassmembers class **$WhenMappings {
    <fields>;
}

# ── kotlinx.serialization ─────────────────────────────────
# 序列化器由编译器生成的 $$serializer / Companion.serializer() 提供，名字被改会运行期抛
# SerializationException（且只在走到该 DTO 时炸）。对本工程自己的 @Serializable 类按官方规则保留。
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class com.gimw.arco.**
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-keep,includedescriptorclasses class com.gimw.arco.**$$serializer { *; }
-keepclassmembers class com.gimw.arco.** {
    *** Companion;
}
-keepclasseswithmembers class com.gimw.arco.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ── Room ──────────────────────────────────────────────────
# 实体/DAO 由生成的实现类按名字引用；RoomDatabase 子类由 Room 反射加载。
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# ── WorkManager：Worker 由类名反射实例化 ──────────────────
# 🔴 KeepAliveWorker 是 CoroutineWorker；类名被改或构造器被裁 ⇒ 周期任务运行期崩溃。
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ── BuildConfig：字段被直接引用，防止被内联/改名 ──────────
-keep class com.gimw.arco.BuildConfig { *; }

# ── 枚举：values()/valueOf() 依赖反射 ─────────────────────
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

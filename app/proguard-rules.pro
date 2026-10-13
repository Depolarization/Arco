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

# ── release androidTest instrumentation（DebugCredentialInjector）────────────────
# testBuildType="release" ⇒ androidTest APK 也走 R8，且 AGP 对 androidTest 运行 applymapping，
# 于是「app 类名」两边一致（注入器调 com.gimw.arco.data.auth.** 能对上）。
# 但**方法级成员不共享**：app 的 R8 运行把「只有测试代码才会调」的方法当死代码裁掉；
# 运行期类加载器解析短名时先命中 app dex 那份 ⇒ NoSuchMethodError（实测案例：
# kotlin.io.FilesKt.readText$default，两边都被命名 q4.a，app 侧被裁 ⇒ instrument 崩）。
# 应对分两层：
#   ① 注入器自身只用框架类（android.*/java.*/org.json）+ 纯 java.io，不碰 kotlin.io 扩展；
#   ② app 侧必须保留的唯一一条：runBlocking —— 全工程**没有业务代码调用**它
#      （RecordsViewModel 里只有"禁止 runBlocking"的注释），只有注入器需要。
# 保留 BuildersKt 的成员会连带保留其调用闭包（BlockingEventLoop/EventLoop/Dispatchers...），
# 这些类名仍照常混淆，泄露面仅是"某处用了协程"这一信息。不要再加更多 keep。
-keepclassmembers class kotlinx.coroutines.BuildersKt { *; }

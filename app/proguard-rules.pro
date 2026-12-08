# 小勤爱学习 —— release 混淆/瘦身规则
#
# 目标：开 minifyEnabled + shrinkResources 把整包从 12.5MB 压下来，
# 同时不动那些「靠名字被系统/框架找」的类。

# 1) 广播接收器、桌面小组件、Worker：系统按 manifest 里的类名实例化
-keep class com.shu.qusthelper.NightSyncReceiver { *; }
-keep class com.shu.qusthelper.widget.ScheduleWidget { *; }
-keep class com.shu.qusthelper.reminder.ClassReminderReceiver { *; }
-keep class com.shu.qusthelper.reminder.ReminderBootReceiver { *; }

# 2) WorkManager 用反射按类名建 Worker（虽然有默认规则，显式留一份更稳）
-keep class com.shu.qusthelper.SyncWorker { *; }
-keep class com.shu.qusthelper.reminder.** { *; }

# 3) OkHttp 在部分平台会引用可选依赖，缺了只是 warning
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# 4) 保留注解/泛型签名，Compose 与 kotlinx 的默认规则要它们
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# 5) WebView 里 JS 接口（登录页兜底）按名字回调
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

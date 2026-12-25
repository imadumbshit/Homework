# Keep Retrofit / Gson models
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keep class com.screenlens.ai.data.remote.dto.** { *; }
-keep class com.screenlens.ai.domain.model.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

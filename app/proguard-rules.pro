# Add project specific ProGuard rules here.

# Jsoup（无反射调用，由 R8 按需裁剪）
-dontwarn org.jspecify.annotations.NullMarked

# OkHttp / Okio（自带官方 consumer ProGuard 规则，交由 R8 按需裁剪）
-dontwarn okhttp3.**
-dontwarn okio.**

# Coil 图片加载
-dontwarn coil.**

# ZXing 二维码（仅使用 QRCodeWriter，由 R8 裁剪其他码制）
-dontwarn com.google.zxing.**

# Compose 相关
-dontwarn androidx.compose.**

# Kotlin 协程
-dontwarn kotlinx.coroutines.**

# RSA 加密（javax.crypto 为系统类，无需 keep）
-dontwarn javax.crypto.**

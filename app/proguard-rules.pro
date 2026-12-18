# Unused code is removed and names are shortened (smaller app). Line numbers stay for crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-allowaccessmodification
-repackageclasses ''

# OpenCV is called from and into native code.
-keep class org.opencv.** { *; }

# PdfBox looks some of its classes up by name.
-keep class com.tom_roush.** { *; }
# Optional JPEG 2000 and logging parts which are not bundled.
-dontwarn com.gemalto.jp2.**
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**

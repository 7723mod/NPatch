-repackageclasses 'top.nkbe.npatch.metaloader.internal'

-keep class top.nkbe.npatch.metaloader.** {
    *;
}
-keep class org.lsposed.hiddenapibypass.** {
    *;
}
-keep class top.nkbe.npatch.share.Constants {
    *;
}
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

-dontwarn org.lsposed.hiddenapibypass.**
-dontwarn androidx.annotation.NonNull
-dontwarn androidx.annotation.Nullable
-dontwarn androidx.annotation.VisibleForTesting

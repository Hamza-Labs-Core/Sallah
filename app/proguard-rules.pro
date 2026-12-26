# Keep FileProvider, MainActivity, and ShareCopyActivity entry points
-keep class com.copyimage.share.MainActivity { *; }
-keep class com.copyimage.share.ShareCopyActivity { *; }
-keep class com.copyimage.share.clipboard.ImageClipboardFileProvider { *; }
-keep class androidx.core.content.FileProvider { *; }

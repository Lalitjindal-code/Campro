# Camera2 API uses reflection internally - keep callbacks
-keepclassmembers class * extends android.hardware.camera2.CameraDevice$StateCallback { *; }
-keepclassmembers class * extends android.hardware.camera2.CameraCaptureSession$StateCallback { *; }

# Keep application entry points
-keep class com.prox.camera.CameraApp { *; }
-keep class com.prox.camera.MainActivity { *; }

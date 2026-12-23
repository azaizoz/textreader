# Tesseract JNI: native methods must keep their names.
-keep class com.googlecode.tesseract.android.TessBaseAPI { *; }
-keep class com.googlecode.tesseract.android.TessBaseAPI$* { *; }
# PDFBox / BouncyCastle: only warn-suppress optional desktop APIs;
# unreachable crypto/signature code is shrunk away and the PDF path is
# smoke-tested on the minified build.
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn org.bouncycastle.**
-dontwarn com.tom_roush.**

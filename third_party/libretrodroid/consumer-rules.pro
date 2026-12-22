
# Onzetec Games (netplay): o JNI chama onFrame pelo nome.
-keep interface com.swordfish.libretrodroid.LibretroDroid$NetplayHook { *; }
-keep class * implements com.swordfish.libretrodroid.LibretroDroid$NetplayHook { boolean onFrame(int[], int[]); }

# Onzetec Games (conquistas): o JNI chama os métodos estáticos pelo nome.
-keep class com.swordfish.libretrodroid.Cheevos { *; }

package com.example.axmanager;

public class NativeLoader {
    static {
        // اول وابستگی، بعد منو
        System.loadLibrary("Ares");
        System.loadLibrary("codmmenu");
    }

    public static void init() {
        // صدا زدن در onCreate برای لود زودهنگام
    }
}

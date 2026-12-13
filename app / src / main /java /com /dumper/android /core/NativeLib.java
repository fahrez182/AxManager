package com.amyrhsyntwklw8.axmanager;

import android.util.Log;

public class NativeLib {
    private static final String TAG = "AxManager_Safe";
    private static boolean isLibraryLoaded = false;

    static {
        try {
            // تلاش برای بارگذاری کتابخانه
            System.loadLibrary("codmmenu");
            isLibraryLoaded = true;
            Log.d(TAG, "✅ Library loaded successfully!");
        } catch (UnsatisfiedLinkError | Exception e) {
            // اگر فایل .so نبود یا مشکل داشت، اینجا خطا می‌گیرد اما برنامه کرش نمی‌کند
            isLibraryLoaded = false;
            Log.e(TAG, "❌ Critical Error: libcodmmenu.so not found or corrupted!");
        }
    }

    /**
     * چک می‌کند که آیا کتابخانه برای استفاده آماده است یا خیر
     */
    public boolean isReady() {
        return isLibraryLoaded;
    }

    /**
     * متد تزریق با قابلیت مدیریت خطا
     */
    public void safeInject() {
        if (isLibraryLoaded) {
            try {
                injectMenu();
            } catch (UnsatisfiedLinkError e) {
                Log.e(TAG, "Native method call failed!");
            }
        } else {
            Log.w(TAG, "Cannot inject: Library is NOT loaded. Check your .so file.");
        }
    }

    // متدهای اصلی که باید در C++ پیاده شده باشند
    private native boolean injectMenu();
    private native void setResolution(int res);
}

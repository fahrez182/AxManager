package frb.axeron.manager;

import android.util.Log;

/**
 * این کلاس مسئول ارتباط بین رابط کاربری AxManager 
 * و کتابخانه اصلی libcodmmenu.so است.
 */
public class NativeLib {

    private static final String TAG = "AxManager_Native";

    static {
        try {
            // بارگذاری فایل اصلی شما
            System.loadLibrary("codmmenu"); 
            Log.d(TAG, "Successfully loaded libcodmmenu.so");
        } catch (UnsatisfiedLinkError e) {
            Log.e(TAG, "Failed to load libcodmmenu.so. Make sure it is in jniLibs folder.");
        }
    }

    /**
     * متد برای شروع فرآیند تزریق (Injection) در بازی
     * @return true اگر تزریق با موفقیت شروع شد
     */
    public native boolean injectMenu();

    /**
     * متد برای تغییر تنظیمات (مانند رزولوشن که در پروژه ذکر کردید)
     * @param resolutionValue مقدار رزولوشن جدید
     */
    public native void setResolution(int resolutionValue);

    /**
     * متد برای غیرفعال کردن منو
     */
    public native void disableMenu();
}

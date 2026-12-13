package frb.axeron.manager.codm

import java.util.Locale

internal data class CodmSnapshot(
    val thermalStatus: Int,
    val batteryPercent: Int?,
    val batteryTemperatureTenths: Int?,
    val charging: Boolean?,
)

internal object CodmDiagnosticPrompt {
    fun format(snapshot: CodmSnapshot): String {
        val thermal = when (snapshot.thermalStatus) {
            0 -> "عادی"
            1 -> "فشار گرمایی کم"
            2 -> "فشار گرمایی متوسط"
            3 -> "فشار گرمایی شدید"
            4 -> "فشار گرمایی بحرانی"
            5 -> "فشار گرمایی اضطراری"
            6 -> "خطر خاموش‌شدن"
            else -> "نامشخص"
        }
        val battery = snapshot.batteryPercent?.takeIf { it in 0..100 }?.let { "$it٪" } ?: "نامشخص"
        val temperature = snapshot.batteryTemperatureTenths?.takeIf { it in -400..1000 }
            ?.let { String.format(Locale.ROOT, "%.1f", it / 10.0) + " درجهٔ سانتی‌گراد" } ?: "نامشخص"
        val charging = when (snapshot.charging) { true -> "بله"; false -> "خیر"; null -> "نامشخص" }
        return "برای پایداری Call of Duty: Mobile دو پیشنهاد کوتاه به فارسی بده. " +
            "فقط از داده‌های موجود استفاده کن؛ عدد FPS را حدس نزن.\n" +
            "فشار گرمایی سیستم: $thermal\nباتری: $battery\nدمای باتری: $temperature\n" +
            "در حال شارژ: $charging\nFPS بازی: اندازه‌گیری نشده"
    }
}

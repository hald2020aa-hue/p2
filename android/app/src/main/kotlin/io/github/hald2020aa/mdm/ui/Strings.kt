package io.github.hald2020aa.mdm.ui

import io.github.hald2020aa.mdm.core.Category
import io.github.hald2020aa.mdm.core.Language
import io.github.hald2020aa.mdm.core.Priority
import io.github.hald2020aa.mdm.core.Status
import java.util.Locale

/** The interface language, set from the settings. */
object Lang {
    private val systemArabic = Locale.getDefault().language == "ar"
    @Volatile var arabic = systemArabic

    fun apply(language: Language) {
        arabic = when (language) {
            Language.ARABIC -> true
            Language.ENGLISH -> false
            Language.SYSTEM -> systemArabic
        }
    }
}

fun tr(english: String, arabic: String): String = if (Lang.arabic) arabic else english

fun Status.label() = when (this) {
    Status.QUEUED -> tr("Queued", "في الانتظار")
    Status.ACTIVE -> tr("Downloading", "جاري التنزيل")
    Status.PAUSED -> tr("Paused", "متوقف مؤقتاً")
    Status.COMPLETED -> tr("Completed", "مكتمل")
    Status.FAILED -> tr("Failed", "فشل")
    Status.CANCELLED -> tr("Cancelled", "ملغى")
    Status.WAITING_NETWORK -> tr("Waiting for network", "بانتظار الشبكة")
    Status.WAITING_RETRY -> tr("Retrying soon", "إعادة المحاولة قريباً")
    Status.SCHEDULED -> tr("Scheduled", "مجدول")
}

fun Priority.label() = when (this) {
    Priority.HIGH -> tr("High", "عالية")
    Priority.NORMAL -> tr("Normal", "عادية")
    Priority.LOW -> tr("Low", "منخفضة")
}

fun Category.label() = when (this) {
    Category.VIDEO -> tr("Video", "الفيديو")
    Category.AUDIO -> tr("Music", "الموسيقى")
    Category.ARCHIVE -> tr("Compressed", "المضغوطة")
    Category.DOCUMENT -> tr("Documents", "المستندات")
    Category.APP -> tr("Apps", "التطبيقات")
    Category.IMAGE -> tr("Images", "الصور")
    Category.OTHER -> tr("Other", "أخرى")
}

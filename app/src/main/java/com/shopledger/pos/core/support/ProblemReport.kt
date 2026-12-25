package com.shopledger.pos.core.support

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.shopledger.pos.BuildConfig
import com.shopledger.pos.core.error.AppErrorManager
import com.shopledger.pos.core.update.AppUpdateManager
import com.shopledger.pos.data.local.LpsDatabase
import com.shopledger.pos.ui.i18n.AppLanguageStore

/**
 * A short text the shopkeeper can send to support. It says which phone and app version, and where the app last crashed.
 * It never contains items, prices, customers or messages of an error (those can quote what was typed).
 */
object ProblemReport {

    /** Support number in international form without "+", or blank when none was set at build time (then it is not shown). */
    val supportWhatsApp: String get() = BuildConfig.SUPPORT_WHATSAPP.filter { it in '0'..'9' }

    fun build(context: Context): String {
        val (versionName, versionCode) = AppUpdateManager.getCurrentVersionInfo(context)
        val dbMb = context.getDatabasePath(LpsDatabase.DB_NAME).length() / MB
        val freeMb = context.filesDir.usableSpace / MB
        return format(
            appVersion = "$versionName ($versionCode)",
            phone = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            language = AppLanguageStore.get(context).tag,
            freeMb = freeMb,
            dataMb = dbMb,
            lastCrash = AppErrorManager.lastCrashReport(context),
        )
    }

    internal fun format(
        appVersion: String, phone: String, android: String, language: String, freeMb: Long, dataMb: Long, lastCrash: String?,
    ): String = buildString {
        appendLine("ShopLedger problem report")
        appendLine("App: $appVersion")
        appendLine("Phone: $phone")
        appendLine("Android: $android")
        appendLine("Language: $language")
        appendLine("Free storage: $freeMb MB, shop data: $dataMb MB")
        append("Last crash: ${lastCrash ?: "none"}")
    }

    /**
     * The kinds of error and the app's own code lines, without any error message: a message may contain a customer's name
     * or an amount, a code line cannot.
     */
    fun describeCrash(throwable: Throwable): String = buildString {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 4) {
            if (depth > 0) append("\ncaused by ")
            append(current.javaClass.name)
            val frames = current.stackTrace
            val own = frames.filter { it.className.startsWith("com.shopledger.pos") }.take(6)
            (frames.take(2) + own).distinct().forEach { append("\n  at ${it.className}.${it.methodName}:${it.lineNumber}") }
            current = current.cause?.takeIf { it !== current }
            depth++
        }
    }.take(2000)

    /** Opens the support chat with the report filled in, or the share sheet when there is no support number. */
    fun send(context: Context, report: String, chooserTitle: String) {
        val number = supportWhatsApp
        if (number.isNotEmpty()) {
            val chat = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number?text=${Uri.encode(report)}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(chat) }.isSuccess) return
        }
        val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
        context.startActivity(Intent.createChooser(share, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private const val MB = 1024L * 1024L
}

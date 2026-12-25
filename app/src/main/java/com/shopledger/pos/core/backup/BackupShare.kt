package com.shopledger.pos.core.backup

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

object BackupShare {
    /** Shares [file] through the app's FileProvider (`cache/backups/`), copying it there if needed. */
    fun share(context: Context, file: File, title: String) {
        context.startActivity(chooserIntent(context, file, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The share sheet for [file], for callers that need to know when the owner comes back from it. */
    fun chooserIntent(context: Context, file: File, title: String): Intent {
        val dir = File(context.cacheDir, "backups").apply { mkdirs() }
        if (file.parentFile != dir) {
            // Plaintext support copies must not pile up: drop older ones (exports are pruned by BackupManager).
            dir.listFiles()?.forEach { old ->
                if (old.isFile && old.name != file.name && !(old.name.startsWith("ShopLedger-backup-") && old.name.endsWith(".slbak"))) {
                    runCatching { old.delete() }
                }
            }
        }
        val shareable = if (file.parentFile == dir) file else File(dir, file.name).also { file.copyTo(it, overwrite = true) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shareable)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/octet-stream")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", uri)
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

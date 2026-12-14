package com.simoneluconi.betterauto

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/** Opens Android's own package installer after the user taps the update notification. */
class InstallUpdateActivity : Activity() {
    private var waitingForInstallPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        continueInstall()
    }

    private fun continueInstall() {
        val apk = File(cacheDir, "updates/ALPICar.apk")
        if (!apk.isFile) {
            finish()
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            waitingForInstallPermission = true
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")),
                REQUEST_INSTALL_PERMISSION,
            )
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", apk)
        val install = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
        startActivity(install)
        finish()
    }

    @Deprecated("The system settings screen returns through this callback.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_INSTALL_PERMISSION && waitingForInstallPermission) {
            waitingForInstallPermission = false
            if (packageManager.canRequestPackageInstalls()) continueInstall() else finish()
        }
    }

    private companion object {
        const val REQUEST_INSTALL_PERMISSION = 7403
    }
}

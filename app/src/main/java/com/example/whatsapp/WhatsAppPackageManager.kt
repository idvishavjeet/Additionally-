package com.example.whatsapp

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object WhatsAppPackageRegistry {
    const val PACKAGE_MESSENGER = "com.whatsapp"
    const val PACKAGE_BUSINESS = "com.whatsapp.w4b"

    val SUPPORTED_PACKAGES: Set<String> = setOf(PACKAGE_MESSENGER, PACKAGE_BUSINESS)

    fun isSupportedPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return packageName in SUPPORTED_PACKAGES
    }

    fun resolveType(packageName: String?): ApplicationType? =
        ApplicationType.fromPackageName(packageName)
}

class WhatsAppPackageManager(private val context: Context) {

    fun isPackageInstalled(packageName: String): Boolean {
        if (!WhatsAppPackageRegistry.isSupportedPackage(packageName)) return false
        return try {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun inspectInstalledApplications(
        selectedPackages: Set<String> = emptySet(),
        enabledPackages: Set<String> = emptySet()
    ): List<WhatsAppApplication> {
        return ApplicationType.entries.map { appType ->
            val pkg = appType.packageName
            WhatsAppApplication(
                packageName = pkg,
                applicationName = appType.displayName,
                applicationType = appType,
                installed = isPackageInstalled(pkg),
                selected = pkg in selectedPackages,
                automationEnabled = pkg in enabledPackages
            )
        }
    }
}

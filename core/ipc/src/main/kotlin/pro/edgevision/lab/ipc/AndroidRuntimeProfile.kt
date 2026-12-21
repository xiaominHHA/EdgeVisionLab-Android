package pro.edgevision.lab.ipc

import android.content.Context
import android.content.pm.PackageManager
import pro.edgevision.lab.inference.RuntimeProfile

private const val PROFILE_METADATA = "pro.edgevision.lab.RUNTIME_PROFILE"

@Suppress("DEPRECATION")
fun Context.edgeVisionRuntimeProfile(): RuntimeProfile {
    val entry = packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
        .metaData?.getString(PROFILE_METADATA)
    return if (entry == null) RuntimeProfile.BASELINE else RuntimeProfile.parse(entry)
}

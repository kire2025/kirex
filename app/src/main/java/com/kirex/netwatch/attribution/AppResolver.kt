package com.kirex.netwatch.attribution

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import android.system.OsConstants
import com.kirex.netwatch.packet.IpV4Packet
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap

data class AppIdentity(
    val uid: Int,
    val appName: String,
    val packageName: String,
    val appVersion: String = ""
)

class AppResolver(context: Context) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val packageManager = context.packageManager
    private val uidCache = ConcurrentHashMap<Int, AppIdentity>()

    fun resolveForConnection(
        ipProtocol: Int,
        srcIpBytes: ByteArray,
        srcPort: Int,
        dstIpBytes: ByteArray,
        dstPort: Int
    ): AppIdentity {
        val osProto = when (ipProtocol) {
            IpV4Packet.PROTOCOL_TCP -> OsConstants.IPPROTO_TCP
            IpV4Packet.PROTOCOL_UDP -> OsConstants.IPPROTO_UDP
            else -> return UNKNOWN_APP
        }

        val uid = try {
            val local = InetSocketAddress(InetAddress.getByAddress(srcIpBytes), srcPort)
            val remote = InetSocketAddress(InetAddress.getByAddress(dstIpBytes), dstPort)
            connectivityManager.getConnectionOwnerUid(osProto, local, remote)
        } catch (_: SecurityException) {
            Process.INVALID_UID
        } catch (_: Exception) {
            Process.INVALID_UID
        }

        return resolveUid(uid)
    }

    fun resolveUid(uid: Int): AppIdentity {
        if (uid == Process.INVALID_UID || uid < 0) return UNKNOWN_APP
        return uidCache.computeIfAbsent(uid) { lookupUid(it) }
    }

    private fun lookupUid(uid: Int): AppIdentity {
        when (uid) {
            0 -> return AppIdentity(0, "Kernel / Root", "android.root", "system")
            1000 -> return AppIdentity(1000, "Android System", "android", Build.VERSION.RELEASE)
            1051 -> return AppIdentity(1051, "System DNS Resolver", "system.netd", Build.VERSION.RELEASE)
        }

        val packages = try {
            packageManager.getPackagesForUid(uid)
        } catch (_: Exception) {
            null
        }

        if (packages.isNullOrEmpty()) {
            val name = try {
                packageManager.getNameForUid(uid)
            } catch (_: Exception) {
                null
            }
            return AppIdentity(
                uid = uid,
                appName = name ?: "UID $uid",
                packageName = name ?: "uid.$uid"
            )
        }

        val primaryPkg = packages[0]
        val appLabel = try {
            val appInfo = packageManager.getApplicationInfo(primaryPkg, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            primaryPkg
        }

        val versionString = lookupPackageVersion(primaryPkg)
        val displayName = if (packages.size > 1) "$appLabel (+${packages.size - 1})" else appLabel
        return AppIdentity(
            uid = uid,
            appName = displayName,
            packageName = primaryPkg,
            appVersion = versionString
        )
    }

    private fun lookupPackageVersion(packageName: String): String {
        return try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0)
            }
            val vName = pkgInfo.versionName ?: "?"
            val vCode = pkgInfo.longVersionCode
            "$vName ($vCode)"
        } catch (_: Exception) {
            ""
        }
    }

    fun clearCache() = uidCache.clear()

    companion object {
        val UNKNOWN_APP = AppIdentity(
            uid = Process.INVALID_UID,
            appName = "Unknown / System",
            packageName = "unknown"
        )
    }
}

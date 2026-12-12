package frb.axeron.server.compat

import android.content.pm.PackageInfo
import android.content.pm.UserInfo
import android.os.Build
import android.os.IBinder
import android.os.ServiceManager

/**
 * Android 17 (SDK 37) compatibility for the hidden PackageManager/UserManager calls.
 *
 * rikka.hidden.compat 4.4.0 links against the old descriptors:
 *  - `IPackageManager.getInstalledPackages(JI)ParceledListSlice`
 *    (Android 17 returns `android.content.pm.PackageInfoList` instead)
 *  - `IUserManager.getUsers(ZZZ)List`
 *    (Android 16.0.0_r3+ and 17 expose `getUsers(Z)` instead)
 *
 * On Android 17 both calls throw NoSuchMethodError, which the NoThrow wrappers swallow into
 * empty lists: [frb.axeron.server.AxeronService.resolveRunningManager] then finds no owner for
 * the server's APK and the server exits with "no package owns the APK this server runs from".
 * Same root cause as RikkaW/HiddenApi#11 (fixed upstream in 4.5.0, not published to Maven
 * Central yet: RikkaW/HiddenApi#12). See fahrez182/AxManager#273.
 *
 * These helpers call the runtime interfaces through reflection, so the method lookup is by name
 * and parameter types only and keeps working whichever signature the platform exposes. When
 * dev.rikka.hidden:compat 4.5.0 is published, call sites can go back to PackageManagerApis /
 * UserManagerApis and this file can be deleted.
 */
object HiddenApiCompat {

    /** Android 16. */
    private const val API_BAKLAVA = 36

    private val packageManager: Any by lazy {
        asInterface("android.content.pm.IPackageManager\$Stub", "package")
    }

    private val userManager: Any by lazy {
        asInterface("android.os.IUserManager\$Stub", "user")
    }

    private fun asInterface(stub: String, service: String): Any {
        val binder: IBinder = ServiceManager.getService(service)
        return Class.forName(stub)
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)!!
    }

    /**
     * Like `rikka.hidden.compat.PackageManagerApis.getInstalledPackagesNoThrow`, but tolerant of
     * the return type change (`ParceledListSlice` -> `PackageInfoList`) and the pre-13
     * `(int, int)` overload.
     */
    @JvmStatic
    fun getInstalledPackagesNoThrow(flags: Long, userId: Int): List<PackageInfo> = try {
        val pm = packageManager
        val result = try {
            pm.javaClass
                .getMethod(
                    "getInstalledPackages",
                    Long::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                )
                .invoke(pm, flags, userId)
        } catch (e: NoSuchMethodException) {
            pm.javaClass
                .getMethod(
                    "getInstalledPackages",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType
                )
                .invoke(pm, flags.toInt(), userId)
        }
        when (result) {
            null -> emptyList()
            is List<*> -> result.filterIsInstance<PackageInfo>()
            // ParceledListSlice, and PackageInfoList (its subclass on Android 17)
            else -> (result.javaClass.getMethod("getList").invoke(result) as? List<*>)
                ?.filterIsInstance<PackageInfo>() ?: emptyList()
        }
    } catch (t: Throwable) {
        emptyList()
    }

    /** Like `rikka.hidden.compat.UserManagerApis.getUserIdsNoThrow`. */
    @JvmStatic
    fun getUserIdsNoThrow(): Collection<Int> = getUserIdsNoThrow(true, true, true)

    /** Like `rikka.hidden.compat.UserManagerApis.getUserIdsNoThrow`. */
    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun getUserIdsNoThrow(
        excludePartial: Boolean,
        excludeDying: Boolean,
        excludePreCreated: Boolean
    ): Collection<Int> {
        val result = LinkedHashSet<Int>()
        try {
            for (user in getUsers(excludePartial, excludeDying, excludePreCreated)) {
                result.add(user.id)
            }
        } catch (t: Throwable) {
            result.add(0)
        }
        return result
    }

    @Suppress("UNCHECKED_CAST")
    private fun getUsers(
        excludePartial: Boolean,
        excludeDying: Boolean,
        excludePreCreated: Boolean
    ): List<UserInfo> {
        val um = userManager
        val triple: () -> List<UserInfo> = {
            um.javaClass
                .getMethod(
                    "getUsers",
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType
                )
                .invoke(um, excludePartial, excludeDying, excludePreCreated) as List<UserInfo>
        }
        val single: () -> List<UserInfo> = {
            um.javaClass
                .getMethod("getUsers", Boolean::class.javaPrimitiveType)
                .invoke(um, excludeDying) as List<UserInfo>
        }
        // Mirrors RikkaW/HiddenApi#11: the 3-arg overload runs on Android 11 through
        // 16.0.0_r2, the 1-arg one everywhere else (7-10 and 16.0.0_r3+/17).
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            Build.VERSION.SDK_INT < API_BAKLAVA
        ) {
            triple()
        } else {
            try {
                single()
            } catch (e: NoSuchMethodException) {
                triple()
            }
        }
    }
}

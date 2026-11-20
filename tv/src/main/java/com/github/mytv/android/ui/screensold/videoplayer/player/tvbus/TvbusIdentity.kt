// API 37 里 PackageManager 有一批抽象成员已废弃（addPackageToPreferred 之类），
// 继承就必须实现，压制告警免得刷屏。
@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package com.github.mytv.android.ui.screensold.videoplayer.player.tvbus

import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ChangedPackages
import android.content.pm.FeatureInfo
import android.content.pm.InstrumentationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionGroupInfo
import android.content.pm.PermissionInfo
import android.content.pm.ProviderInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.content.pm.SharedLibraryInfo
import android.content.pm.Signature
import android.content.pm.VersionedPackage
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.UserHandle

/**
 * 伪造调用者身份的 Context。
 *
 * provider 的引擎在 `init()` 时会读包名和签名，拿到的必须是配置里 `pkg`/`sign` 那一套。
 * 配的 `sign` 是自签名假证书（subject 形如 `C=xyz, ST=zzyy, ...`），没有真 App 用它签，
 * 所以这道校验任何真实 APK 都过不了，只能在这里伪造。
 *
 * 只重写 [getPackageName] 与 [getPackageManager]，其余全部转给 base：
 * 引擎要拿 filesDir / 资源之类的仍然是真的。
 */
internal class TvbusContext(
    base: Context,
    private val pkg: String,
    private val sign: ByteArray,
) : ContextWrapper(base) {

    override fun getPackageName(): String = pkg

    override fun getPackageManager(): PackageManager = TvbusPackageManager(
        real = super.getPackageManager(),
        pkg = pkg,
        sign = sign,
    )
}

/**
 * 假 PackageManager：三个与身份相关的方法给假值，其余转真实现。
 *
 * 之所以必须继承而不是用动态代理——`PackageManager` 是抽象类不是接口，`Proxy` 只能代理接口。
 * 转真实现而不是像上游那样返回 null：引擎万一读到别的信息，拿到真空值比拿到假值更难查。
 *
 * 成员清单按 compileSdk 37 的抽象成员逐条对过，漏一个就编不过。
 */
private class TvbusPackageManager(
    private val real: PackageManager,
    private val pkg: String,
    private val sign: ByteArray,
) : PackageManager() {

    // ---------- 伪造的三个 ----------

    override fun getPackageInfo(packageName: String, flags: Int): PackageInfo =
        PackageInfo().apply {
            this.packageName = pkg
            signatures = arrayOf(Signature(sign))
        }

    override fun getPackageInfo(versionedPackage: VersionedPackage, flags: Int): PackageInfo =
        getPackageInfo(versionedPackage.packageName, flags)

    override fun checkSignatures(packageName1: String, packageName2: String): Int = SIGNATURE_MATCH

    override fun checkSignatures(uid1: Int, uid2: Int): Int = SIGNATURE_MATCH

    // ---------- 以下全部转真实现 ----------

    override fun getPackageUid(packageName: String, flags: Int): Int =
        real.getPackageUid(packageName, flags)

    override fun getPackagesForUid(uid: Int): Array<String>? = real.getPackagesForUid(uid)

    override fun getNameForUid(uid: Int): String? = real.getNameForUid(uid)

    override fun getPackageGids(packageName: String): IntArray = real.getPackageGids(packageName)

    override fun getPackageGids(packageName: String, flags: Int): IntArray =
        real.getPackageGids(packageName, flags)

    override fun getPermissionInfo(permName: String, flags: Int): PermissionInfo =
        real.getPermissionInfo(permName, flags)

    override fun queryPermissionsByGroup(group: String?, flags: Int): List<PermissionInfo> =
        real.queryPermissionsByGroup(group, flags)

    override fun getPermissionGroupInfo(name: String, flags: Int): PermissionGroupInfo =
        real.getPermissionGroupInfo(name, flags)

    override fun getAllPermissionGroups(flags: Int): List<PermissionGroupInfo> =
        real.getAllPermissionGroups(flags)

    override fun getApplicationInfo(packageName: String, flags: Int): ApplicationInfo =
        real.getApplicationInfo(packageName, flags)

    override fun getActivityInfo(component: ComponentName, flags: Int): ActivityInfo =
        real.getActivityInfo(component, flags)

    override fun getReceiverInfo(component: ComponentName, flags: Int): ActivityInfo =
        real.getReceiverInfo(component, flags)

    override fun getServiceInfo(component: ComponentName, flags: Int): ServiceInfo =
        real.getServiceInfo(component, flags)

    override fun getProviderInfo(component: ComponentName, flags: Int): ProviderInfo =
        real.getProviderInfo(component, flags)

    override fun getInstalledPackages(flags: Int): List<PackageInfo> =
        real.getInstalledPackages(flags)

    override fun getPackagesHoldingPermissions(permissions: Array<String>, flags: Int): List<PackageInfo> =
        real.getPackagesHoldingPermissions(permissions, flags)

    override fun getInstalledApplications(flags: Int): List<ApplicationInfo> =
        real.getInstalledApplications(flags)

    override fun getInstrumentationInfo(className: ComponentName, flags: Int): InstrumentationInfo =
        real.getInstrumentationInfo(className, flags)

    override fun queryInstrumentation(targetPackage: String, flags: Int): List<InstrumentationInfo> =
        real.queryInstrumentation(targetPackage, flags)

    override fun isInstantApp(): Boolean = real.isInstantApp()

    override fun isInstantApp(packageName: String): Boolean = real.isInstantApp(packageName)

    override fun getInstantAppCookieMaxBytes(): Int = real.instantAppCookieMaxBytes

    override fun getInstantAppCookie(): ByteArray = real.instantAppCookie

    override fun clearInstantAppCookie() = real.clearInstantAppCookie()

    override fun updateInstantAppCookie(cookie: ByteArray?) = real.updateInstantAppCookie(cookie)

    override fun getSystemSharedLibraryNames(): Array<String>? = real.systemSharedLibraryNames

    override fun getSharedLibraries(flags: Int): List<SharedLibraryInfo> =
        real.getSharedLibraries(flags)

    override fun getChangedPackages(sequenceNumber: Int): ChangedPackages? =
        real.getChangedPackages(sequenceNumber)

    override fun getSystemAvailableFeatures(): Array<FeatureInfo> = real.systemAvailableFeatures

    override fun hasSystemFeature(name: String): Boolean = real.hasSystemFeature(name)

    override fun hasSystemFeature(name: String, version: Int): Boolean =
        real.hasSystemFeature(name, version)

    override fun resolveActivity(intent: Intent, flags: Int): ResolveInfo? =
        real.resolveActivity(intent, flags)

    override fun queryIntentActivities(intent: Intent, flags: Int): List<ResolveInfo> =
        real.queryIntentActivities(intent, flags)

    override fun queryIntentActivityOptions(
        caller: ComponentName?,
        specifics: Array<Intent>?,
        intent: Intent,
        flags: Int,
    ): List<ResolveInfo> = real.queryIntentActivityOptions(caller, specifics, intent, flags)

    override fun queryBroadcastReceivers(intent: Intent, flags: Int): List<ResolveInfo> =
        real.queryBroadcastReceivers(intent, flags)

    override fun resolveService(intent: Intent, flags: Int): ResolveInfo? =
        real.resolveService(intent, flags)

    override fun queryIntentServices(intent: Intent, flags: Int): List<ResolveInfo> =
        real.queryIntentServices(intent, flags)

    override fun queryIntentContentProviders(intent: Intent, flags: Int): List<ResolveInfo> =
        real.queryIntentContentProviders(intent, flags)

    override fun resolveContentProvider(authority: String, flags: Int): ProviderInfo? =
        real.resolveContentProvider(authority, flags)

    override fun queryContentProviders(processName: String?, uid: Int, flags: Int): List<ProviderInfo> =
        real.queryContentProviders(processName, uid, flags)

    override fun getDrawable(packageName: String, resId: Int, appInfo: ApplicationInfo?): Drawable? =
        real.getDrawable(packageName, resId, appInfo)

    override fun getText(packageName: String, resId: Int, appInfo: ApplicationInfo?): CharSequence? =
        real.getText(packageName, resId, appInfo)

    override fun getXml(packageName: String, resId: Int, appInfo: ApplicationInfo?): XmlResourceParser? =
        real.getXml(packageName, resId, appInfo)

    override fun getApplicationLabel(info: ApplicationInfo): CharSequence =
        real.getApplicationLabel(info)

    override fun getResourcesForActivity(activityName: ComponentName): Resources =
        real.getResourcesForActivity(activityName)

    override fun getResourcesForApplication(app: ApplicationInfo): Resources =
        real.getResourcesForApplication(app)

    override fun getResourcesForApplication(packageName: String): Resources =
        real.getResourcesForApplication(packageName)

    override fun verifyPendingInstall(id: Int, verificationCode: Int) =
        real.verifyPendingInstall(id, verificationCode)

    override fun extendVerificationTimeout(id: Int, verificationCodeAtTimeout: Int, millisecondsToDelay: Long) =
        real.extendVerificationTimeout(id, verificationCodeAtTimeout, millisecondsToDelay)

    override fun setInstallerPackageName(targetPackage: String, installerPackageName: String?) =
        real.setInstallerPackageName(targetPackage, installerPackageName)

    override fun getInstallerPackageName(packageName: String): String? =
        real.getInstallerPackageName(packageName)

    override fun addPackageToPreferred(packageName: String) = real.addPackageToPreferred(packageName)

    override fun removePackageFromPreferred(packageName: String) =
        real.removePackageFromPreferred(packageName)

    override fun getPreferredPackages(flags: Int): List<PackageInfo> = real.getPreferredPackages(flags)

    override fun addPreferredActivity(
        filter: IntentFilter,
        match: Int,
        set: Array<ComponentName>?,
        component: ComponentName,
    ) = real.addPreferredActivity(filter, match, set, component)

    override fun clearPackagePreferredActivities(packageName: String) =
        real.clearPackagePreferredActivities(packageName)

    override fun getPreferredActivities(
        outFilters: MutableList<IntentFilter>,
        outActivities: MutableList<ComponentName>,
        packageName: String?,
    ): Int = real.getPreferredActivities(outFilters, outActivities, packageName)

    override fun setComponentEnabledSetting(componentName: ComponentName, newState: Int, flags: Int) =
        real.setComponentEnabledSetting(componentName, newState, flags)

    override fun getComponentEnabledSetting(componentName: ComponentName): Int =
        real.getComponentEnabledSetting(componentName)

    override fun setApplicationEnabledSetting(packageName: String, newState: Int, flags: Int) =
        real.setApplicationEnabledSetting(packageName, newState, flags)

    override fun getApplicationEnabledSetting(packageName: String): Int =
        real.getApplicationEnabledSetting(packageName)

    override fun isSafeMode(): Boolean = real.isSafeMode()

    override fun setApplicationCategoryHint(packageName: String, categoryHint: Int) =
        real.setApplicationCategoryHint(packageName, categoryHint)

    override fun getPackageInstaller(): android.content.pm.PackageInstaller = real.packageInstaller

    override fun canRequestPackageInstalls(): Boolean = real.canRequestPackageInstalls()

    override fun addPermission(info: PermissionInfo): Boolean = real.addPermission(info)

    override fun addPermissionAsync(info: PermissionInfo): Boolean = real.addPermissionAsync(info)

    override fun removePermission(permName: String) = real.removePermission(permName)

    override fun checkPermission(permName: String, packageName: String): Int =
        real.checkPermission(permName, packageName)

    override fun isPermissionRevokedByPolicy(permName: String, packageName: String): Boolean =
        real.isPermissionRevokedByPolicy(permName, packageName)

    override fun getLaunchIntentForPackage(packageName: String): Intent? =
        real.getLaunchIntentForPackage(packageName)

    override fun getLeanbackLaunchIntentForPackage(packageName: String): Intent? =
        real.getLeanbackLaunchIntentForPackage(packageName)

    override fun getActivityIcon(activityName: ComponentName): Drawable =
        real.getActivityIcon(activityName)

    override fun getActivityIcon(intent: Intent): Drawable = real.getActivityIcon(intent)

    override fun getActivityBanner(activityName: ComponentName): Drawable? =
        real.getActivityBanner(activityName)

    override fun getActivityBanner(intent: Intent): Drawable? = real.getActivityBanner(intent)

    override fun getDefaultActivityIcon(): Drawable = real.defaultActivityIcon

    override fun getApplicationIcon(info: ApplicationInfo): Drawable =
        real.getApplicationIcon(info)

    override fun getApplicationIcon(packageName: String): Drawable =
        real.getApplicationIcon(packageName)

    override fun getApplicationBanner(info: ApplicationInfo): Drawable? =
        real.getApplicationBanner(info)

    override fun getApplicationBanner(packageName: String): Drawable? =
        real.getApplicationBanner(packageName)

    override fun getActivityLogo(activityName: ComponentName): Drawable? =
        real.getActivityLogo(activityName)

    override fun getActivityLogo(intent: Intent): Drawable? = real.getActivityLogo(intent)

    override fun getApplicationLogo(info: ApplicationInfo): Drawable? =
        real.getApplicationLogo(info)

    override fun getApplicationLogo(packageName: String): Drawable? =
        real.getApplicationLogo(packageName)

    override fun getUserBadgedIcon(icon: Drawable, user: UserHandle): Drawable =
        real.getUserBadgedIcon(icon, user)

    override fun getUserBadgedDrawableForDensity(
        drawable: Drawable,
        user: UserHandle,
        badgeLocation: Rect?,
        badgeDensity: Int,
    ): Drawable = real.getUserBadgedDrawableForDensity(drawable, user, badgeLocation, badgeDensity)

    override fun getUserBadgedLabel(label: CharSequence, user: UserHandle): CharSequence =
        real.getUserBadgedLabel(label, user)

    override fun currentToCanonicalPackageNames(names: Array<String>): Array<String> =
        real.currentToCanonicalPackageNames(names)

    override fun canonicalToCurrentPackageNames(names: Array<String>): Array<String> =
        real.canonicalToCurrentPackageNames(names)
}

package org.lsposed.lspatch.victorious

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.lsposed.lspatch.R
import org.lsposed.lspatch.data.model.ModuleOrigin
import org.lsposed.lspatch.data.model.ModuleRef
import org.lsposed.lspatch.data.model.PatchMode
import org.lsposed.lspatch.data.model.PatchOrigin
import org.lsposed.lspatch.data.model.PatchRequest
import org.lsposed.lspatch.data.model.PatchTarget
import org.lsposed.lspatch.data.repository.PatchInputs
import org.lsposed.lspatch.data.repository.PatchRequestStore
import org.lsposed.lspatch.lspApp
import org.lsposed.lspatch.share.Constants
import org.lsposed.lspatch.share.PatchConfig
import org.lsposed.lspatch.ui.activity.MainActivity
import org.lsposed.lspatch.util.LSPPackageManager
import org.lsposed.lspatch.util.LSPPackageManager.AppInfo

/**
 * Victorious fork: notices when an app LSPatch-V patched comes back unpatched, and offers to patch it again with the
 * same settings and modules.
 *
 * A patched app is signed with LSPatch's key, so a store cannot update it in place. The way a user gets a newer
 * version is to remove the patched build and install the store's, which leaves an unpatched app behind. This keeps a
 * small record of every patched app it sees; when one of them shows up unpatched, it builds the same [PatchRequest] the
 * user would have filled in by hand, stores it, and posts a notification. Tapping it opens the normal patch screen on
 * that request, so the patch, the uninstall question when signatures differ, and Android's install prompt are all the
 * screens the manager already has. Nothing is installed or removed without the user pressing through them.
 *
 * Integrated-mode apps carry their modules inside the apk, which is gone by the time the update arrives, so the record
 * keeps their package names and the request uses the installed copies of those modules; any that are not installed are
 * named in the notification.
 */
object AutoRepatch {

    private const val TAG = "VictorAutoRepatch"
    private const val CHANNEL_ID = "victorious_auto_repatch"
    const val EXTRA_REQUEST_TOKEN = "victorious.repatch_token"

    data class Record(
        val packageName: String,
        val label: String,
        val configBase64: String,
        val embeddedModules: List<String>,
        val lastUpdateTime: Long,
        /** The patched build's version, so a restore of the same version is not mistaken for an update. */
        val versionCode: Long = 0L,
    )

    private val gson = Gson()
    /** Package to the installed version already offered, so ADDED and REPLACED for one update notify once. */
    private val offered = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val lock = Mutex()
    private val file: File
        get() = lspApp.noBackupFilesDir.resolve("victorious").also { it.mkdirs() }.resolve("auto-repatch.json")

    private fun load(): MutableMap<String, Record> =
        runCatching {
                val type = object : TypeToken<Map<String, Record>>() {}.type
                gson.fromJson<Map<String, Record>>(file.readText(), type)?.toMutableMap()
            }
            .getOrNull() ?: mutableMapOf()

    private fun save(records: Map<String, Record>) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(gson.toJson(records))
        tmp.renameTo(file)
    }

    /**
     * Called after every package event, once the app list has been read again. Refreshes the record of patched apps,
     * then, if [changedPackage] was patched before and is installed unpatched now, offers to patch it again.
     */
    suspend fun onPackageEvent(context: Context, changedPackage: String?, removed: Boolean) =
        withContext(Dispatchers.IO) {
            runCatching {
                    val records = lock.withLock { refresh(LSPPackageManager.appList) }
                    if (removed || changedPackage == null) return@runCatching
                    val record = records[changedPackage] ?: return@runCatching
                    if (!LSPPackageManager.isInstalledWithoutPatch(changedPackage)) return@runCatching
                    val installed =
                        runCatching { lspApp.packageManager.getPackageInfo(changedPackage, 0) }.getOrNull()
                            ?: return@runCatching
                    val installedVersion = versionOf(installed)
                    // Only a newer version is an update. The same version coming back unpatched is the
                    // user restoring the original on purpose, which is not something to nag about.
                    if (installedVersion <= record.versionCode) return@runCatching
                    if (offered.put(changedPackage, installedVersion) == installedVersion) return@runCatching
                    val app =
                        LSPPackageManager.appList.firstOrNull { it.app.packageName == changedPackage }
                            ?: return@runCatching
                    offer(context, app, record)
                }
                .onFailure { Log.w(TAG, "Auto re-patch check failed for $changedPackage", it) }
            Unit
        }

    /** Records every installed patched app; keeps records of apps that are missing or unpatched right now. */
    private fun refresh(apps: List<AppInfo>): Map<String, Record> {
        val records = load()
        var changed = false
        for (app in apps) {
            val raw = app.app.metaData?.getString("lspatch") ?: continue
            val pkg = app.app.packageName
            val info = runCatching { lspApp.packageManager.getPackageInfo(pkg, 0) }.getOrNull() ?: continue
            val lastUpdate = info.lastUpdateTime
            val known = records[pkg]
            if (known != null && known.lastUpdateTime == lastUpdate && known.configBase64 == raw) continue
            val config = PatchInputs.configOf(app)
            val embedded = if (config != null && !config.useManager) embeddedModuleNames(app) else emptyList()
            records[pkg] = Record(pkg, app.label, raw, embedded, lastUpdate, versionOf(info))
            changed = true
        }
        if (changed) save(records)
        return records
    }

    @Suppress("DEPRECATION")
    private fun versionOf(info: android.content.pm.PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()

    private fun embeddedModuleNames(app: AppInfo): List<String> =
        runCatching {
                ZipFile(app.app.sourceDir).use { zip ->
                    zip.entries()
                        .asSequence()
                        .map { it.name }
                        .filter { it.startsWith(Constants.EMBEDDED_MODULES_ASSET_PATH) && it.endsWith(".apk") }
                        .map { it.substringAfterLast('/').removeSuffix(".apk") }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .toList()
                }
            }
            .getOrDefault(emptyList())

    private fun configOf(record: Record): PatchConfig? =
        runCatching {
                gson.fromJson(
                    android.util.Base64.decode(record.configBase64, android.util.Base64.DEFAULT).toString(Charsets.UTF_8),
                    PatchConfig::class.java,
                )
            }
            .getOrNull()

    private suspend fun offer(context: Context, app: AppInfo, record: Record) {
        val config = configOf(record) ?: return
        val mode = PatchMode.of(config.useManager)
        val installedModules = LSPPackageManager.appList.filter { it.isModule }.associateBy { it.app.packageName }
        val modules =
            record.embeddedModules.mapNotNull { pkg ->
                installedModules[pkg]?.let { ModuleRef(pkg, it.app.sourceDir, ModuleOrigin.Installed) }
            }
        val missing = record.embeddedModules - modules.map { it.packageName }.toSet()
        val request =
            PatchRequest(
                token = UUID.randomUUID().toString(),
                target =
                    PatchTarget.InstalledApp(
                        packageName = app.app.packageName,
                        label = app.label,
                        apkPaths = listOf(app.app.sourceDir) + (app.app.splitSourceDirs ?: emptyArray()),
                    ),
                mode = mode,
                debuggable = config.debuggable,
                sigBypassLevel = config.sigBypassLevel,
                injectDex = config.injectDex,
                modules = modules,
                addedPermissions = config.addedPermissions?.toList() ?: emptyList(),
                injectDocumentsProvider = config.injectDocumentsProvider,
                gmsReplacementPackage = config.gmsReplacementPackage,
                declareFakeSignature = config.declareFakeSignature,
                origin = PatchOrigin.New,
            )
        val token = PatchRequestStore.put(request)
        Log.i(TAG, "${app.app.packageName} is back unpatched; offering a re-patch (token $token)")
        notify(context, app, token, missing)
    }

    private fun notify(context: Context, app: AppInfo, token: String, missing: List<String>) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            Log.i(TAG, "Notifications are off; the re-patch waits in the manager instead")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context
                .getSystemService(NotificationManager::class.java)
                .createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.victorious_repatch_channel),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    )
                )
        }
        val open =
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_REQUEST_TOKEN, token)
        val pending =
            PendingIntent.getActivity(
                context,
                app.app.packageName.hashCode(),
                open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val text =
            if (missing.isEmpty()) context.getString(R.string.victorious_repatch_text)
            else context.getString(R.string.victorious_repatch_text_missing, missing.joinToString(", "))
        val notification =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.victorious_repatch_title, app.label))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
        runCatching { NotificationManagerCompat.from(context).notify(app.app.packageName.hashCode(), notification) }
            .onFailure { Log.w(TAG, "Could not post the re-patch notification", it) }
    }
}
